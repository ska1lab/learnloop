"""Budget guard for offline experiment runners.

The guard is transport-agnostic: callers inject an estimator and a transport.
No HTTP or provider SDK is shipped here. Cost arithmetic uses Decimal and stops
before a call whose worst-case projection would exceed either configured cap.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from decimal import Decimal, InvalidOperation
from typing import Any, Callable, Sequence

MILLION = Decimal("1000000")


class BudgetConfigurationError(ValueError):
    pass


def _valid_token_count(value: Any) -> bool:
    return isinstance(value, int) and not isinstance(value, bool) and value >= 0


@dataclass(frozen=True)
class TokenPrice:
    prompt_per_million: Decimal
    completion_per_million: Decimal
    currency: str = "CNY"

    def __post_init__(self) -> None:
        for value in (self.prompt_per_million, self.completion_per_million):
            if not isinstance(value, Decimal) or not value.is_finite() or value < 0:
                raise BudgetConfigurationError("token prices must be finite non-negative Decimals")
        if not isinstance(self.currency, str) or not self.currency.strip():
            raise BudgetConfigurationError("currency is required")

    def cost(self, prompt_tokens: int, completion_tokens: int) -> Decimal:
        if not _valid_token_count(prompt_tokens) or not _valid_token_count(completion_tokens):
            raise ValueError("token counts must be non-negative integers")
        return (
            Decimal(prompt_tokens) * self.prompt_per_million
            + Decimal(completion_tokens) * self.completion_per_million
        ) / MILLION


@dataclass(frozen=True)
class UsageEstimate:
    prompt_tokens: int
    max_completion_tokens: int

    def __post_init__(self) -> None:
        if not _valid_token_count(self.prompt_tokens) or not _valid_token_count(
            self.max_completion_tokens
        ):
            raise BudgetConfigurationError("estimate token counts must be non-negative integers")


@dataclass(frozen=True)
class Usage:
    prompt_tokens: int | None
    completion_tokens: int | None

    def __post_init__(self) -> None:
        for value in (self.prompt_tokens, self.completion_tokens):
            if value is not None and not _valid_token_count(value):
                raise BudgetConfigurationError(
                    "usage token counts must be non-negative integers or null"
                )

    def complete(self) -> bool:
        return self.prompt_tokens is not None and self.completion_tokens is not None


@dataclass
class BudgetResult:
    results: list[dict[str, Any]] = field(default_factory=list)
    unrun: list[Any] = field(default_factory=list)
    stopped_reason: str | None = None
    calls: int = 0
    spent_cost: Decimal | None = None
    cost_status: str = "available"
    price: TokenPrice | None = None

    def to_dict(self) -> dict[str, Any]:
        return {
            "results": self.results,
            "unrun": self.unrun,
            "stopped_reason": self.stopped_reason,
            "calls": self.calls,
            "spent_cost": str(self.spent_cost) if self.spent_cost is not None else None,
            "cost_status": self.cost_status,
            "currency": self.price.currency if self.price else None,
        }


def parse_decimal(value: Any, name: str) -> Decimal:
    if isinstance(value, Decimal):
        result = value
    else:
        try:
            result = Decimal(str(value))
        except (InvalidOperation, ValueError) as exc:
            raise BudgetConfigurationError(f"{name} must be a decimal number") from exc
    if not result.is_finite() or result < 0:
        raise BudgetConfigurationError(f"{name} must be finite and non-negative")
    return result


def run_with_budget(
    requests: Sequence[Any],
    transport: Callable[[Any], Any],
    estimator: Callable[[Any], UsageEstimate],
    *,
    max_calls: int,
    max_cost: Decimal | str | None = None,
    price: TokenPrice | None = None,
) -> BudgetResult:
    if isinstance(max_calls, bool) or not isinstance(max_calls, int) or max_calls < 0:
        raise BudgetConfigurationError("max_calls must be a non-negative integer")
    cost_cap = parse_decimal(max_cost, "max_cost") if max_cost is not None else None
    requests = list(requests)
    result = BudgetResult(price=price)
    if not requests:
        result.spent_cost = Decimal("0") if price is not None else None
        result.cost_status = "available" if price is not None else "unavailable"
        return result
    if cost_cap is not None and price is None:
        result.unrun = requests
        result.stopped_reason = "cost_unavailable"
        result.cost_status = "unavailable"
        return result
    if price is None:
        result.cost_status = "unavailable"
    spent = Decimal("0")

    for index, request in enumerate(requests):
        if result.calls >= max_calls:
            result.unrun = requests[index:]
            result.stopped_reason = "max_calls"
            break
        if cost_cap is not None and spent >= cost_cap:
            result.unrun = requests[index:]
            result.stopped_reason = "max_cost"
            break
        estimate = estimator(request)
        if not isinstance(estimate, UsageEstimate):
            raise BudgetConfigurationError("estimator must return UsageEstimate")
        projected = None
        if price is not None:
            projected = spent + price.cost(estimate.prompt_tokens, estimate.max_completion_tokens)
            if cost_cap is not None and projected > cost_cap:
                result.unrun = requests[index:]
                result.stopped_reason = "max_cost"
                break
        result.calls += 1
        try:
            response = transport(request)
        except Exception as exc:  # keep provider details out of the ledger
            if price is not None and projected is not None:
                spent = projected
            result.results.append(
                {
                    "request_index": index,
                    "status": "error",
                    "error_type": type(exc).__name__,
                }
            )
            if cost_cap is not None and spent >= cost_cap and index + 1 < len(requests):
                result.unrun = requests[index + 1 :]
                result.stopped_reason = "max_cost"
                break
            continue
        usage: Usage | None = None
        if isinstance(response, dict):
            raw_usage = response.get("usage")
            if isinstance(raw_usage, Usage):
                usage = raw_usage
            elif isinstance(raw_usage, dict):
                prompt_tokens = raw_usage.get("prompt_tokens")
                completion_tokens = raw_usage.get("completion_tokens")
                usage = Usage(
                    prompt_tokens if _valid_token_count(prompt_tokens) else None,
                    completion_tokens if _valid_token_count(completion_tokens) else None,
                )
            elif raw_usage is None:
                usage = Usage(None, None)
        if usage is None or (price is not None and not usage.complete()):
            result.results.append(
                {
                    "request_index": index,
                    "status": "ok",
                    "response": response,
                    "cost": None,
                    "cost_status": "unavailable",
                }
            )
            result.cost_status = "unavailable"
            if cost_cap is not None:
                result.unrun = requests[index + 1 :]
                result.stopped_reason = "usage_unavailable"
                break
            continue
        actual_cost = None
        if price is not None and usage is not None and usage.complete():
            actual_cost = price.cost(usage.prompt_tokens, usage.completion_tokens)
            spent += actual_cost
        result.results.append(
            {
                "request_index": index,
                "status": "ok",
                "response": response,
                "usage": {
                    "prompt_tokens": usage.prompt_tokens,
                    "completion_tokens": usage.completion_tokens,
                },
                "cost": str(actual_cost) if actual_cost is not None else None,
                "cost_status": "available" if actual_cost is not None else "unavailable",
            }
        )
        if actual_cost is not None and cost_cap is not None and spent > cost_cap:
            result.unrun = requests[index + 1 :]
            result.stopped_reason = "max_cost_overrun"
            break
        if cost_cap is not None and price is not None and index + 1 < len(requests):
            if spent >= cost_cap:
                result.unrun = requests[index + 1 :]
                result.stopped_reason = "max_cost"
                break
    result.spent_cost = spent if price is not None else None
    return result
