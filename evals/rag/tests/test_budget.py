import json
import unittest
from decimal import Decimal
from pathlib import Path

from rag_eval.budget import (
    BudgetConfigurationError,
    TokenPrice,
    UsageEstimate,
    run_with_budget,
)

PRICE = TokenPrice(Decimal("1.0"), Decimal("2.0"), "CNY")
ESTIMATOR = lambda _request: UsageEstimate(100, 100)  # noqa: E731
WORST_CASE_UNIT = Decimal("0.0003")


class FakeTransport:
    def __init__(self, responses=None):
        self.requests = []
        self.responses = list(responses or [])

    def __call__(self, request):
        self.requests.append(request)
        if self.responses:
            return self.responses.pop(0)
        return {"output": f"answer-{request}", "usage": {"prompt_tokens": 100, "completion_tokens": 100}}


class BudgetTest(unittest.TestCase):
    def test_call_cap_stops_before_next_call(self):
        transport = FakeTransport()
        result = run_with_budget([1, 2, 3], transport, ESTIMATOR, max_calls=2, price=PRICE)
        self.assertEqual(transport.requests, [1, 2])
        self.assertEqual(result.calls, 2)
        self.assertEqual(result.results.__len__(), 2)
        self.assertEqual(result.unrun, [3])
        self.assertEqual(result.stopped_reason, "max_calls")
        self.assertEqual(result.spent_cost, WORST_CASE_UNIT * 2)

    def test_cost_cap_uses_worst_case_projection_and_stops_before_call(self):
        transport = FakeTransport()
        result = run_with_budget(
            [1, 2, 3],
            transport,
            ESTIMATOR,
            max_calls=100,
            max_cost="0.0005",
            price=PRICE,
        )
        self.assertEqual(transport.requests, [1])
        self.assertEqual(result.calls, 1)
        self.assertEqual(result.results[0]["cost"], "0.0003")
        self.assertEqual(result.unrun, [2, 3])
        self.assertEqual(result.stopped_reason, "max_cost")
        self.assertEqual(result.spent_cost, Decimal("0.000300"))
        self.assertEqual(result.cost_status, "available")
        # The second call alone would be affordable, but the cumulative projection is not.
        self.assertLess(result.spent_cost, Decimal("0.0005"))

    def test_exact_budget_is_spent_then_next_call_stops(self):
        transport = FakeTransport()
        result = run_with_budget(
            [1, 2], transport, ESTIMATOR, max_calls=10, max_cost="0.0003", price=PRICE
        )
        self.assertEqual(transport.requests, [1])
        self.assertEqual(result.stopped_reason, "max_cost")
        self.assertEqual(result.unrun, [2])

    def test_missing_price_with_cost_cap_stops_before_any_call(self):
        transport = FakeTransport()
        result = run_with_budget(
            [1, 2], transport, ESTIMATOR, max_calls=10, max_cost="0.01", price=None
        )
        self.assertEqual(transport.requests, [])
        self.assertEqual(result.calls, 0)
        self.assertEqual(result.unrun, [1, 2])
        self.assertEqual(result.stopped_reason, "cost_unavailable")
        self.assertEqual(result.cost_status, "unavailable")

    def test_missing_usage_after_call_marks_cost_unknown_and_stops(self):
        transport = FakeTransport([{"output": "first"}])
        result = run_with_budget(
            [1, 2], transport, ESTIMATOR, max_calls=10, max_cost="0.01", price=PRICE
        )
        self.assertEqual(transport.requests, [1])
        self.assertEqual(result.calls, 1)
        self.assertEqual(result.cost_status, "unavailable")
        self.assertEqual(result.results[0]["cost"], None)
        self.assertEqual(result.stopped_reason, "usage_unavailable")
        self.assertEqual(result.unrun, [2])
        self.assertNotEqual(result.spent_cost, None)

    def test_actual_cost_over_projection_is_reported(self):
        transport = FakeTransport(
            [{"output": "big", "usage": {"prompt_tokens": 100, "completion_tokens": 1000}}]
        )
        result = run_with_budget(
            [1, 2],
            transport,
            lambda _request: UsageEstimate(0, 0),
            max_calls=10,
            max_cost="0.0005",
            price=PRICE,
        )
        self.assertEqual(transport.requests, [1])
        self.assertEqual(result.stopped_reason, "max_cost_overrun")
        self.assertEqual(result.unrun, [2])
        self.assertGreater(result.spent_cost, Decimal("0.0005"))

    def test_fixed_budget_fixture_reproduces_stop(self):
        fixture = json.loads(
            (Path(__file__).parent / "fixtures" / "sample_budget.json").read_text(encoding="utf-8")
        )
        raw_price = fixture["price"]
        price = TokenPrice(
            Decimal(raw_price["prompt_per_million"]),
            Decimal(raw_price["completion_per_million"]),
            raw_price["currency"],
        )
        estimate = UsageEstimate(
            fixture["estimate"]["prompt_tokens"], fixture["estimate"]["max_completion_tokens"]
        )
        usage = fixture["response_usage"]
        transport = FakeTransport(
            [
                {
                    "output": f"answer-{request}",
                    "usage": {
                        "prompt_tokens": usage["prompt_tokens"],
                        "completion_tokens": usage["completion_tokens"],
                    },
                }
                for request in fixture["requests"]
            ]
        )
        result = run_with_budget(
            fixture["requests"],
            transport,
            lambda _request: estimate,
            max_calls=fixture["max_calls"],
            max_cost=fixture["max_cost"],
            price=price,
        )
        expected = fixture["expected"]
        self.assertEqual(result.calls, expected["calls"])
        self.assertEqual(transport.requests, fixture["requests"][: expected["calls"]])
        self.assertEqual(result.unrun, expected["unrun"])
        self.assertEqual(result.stopped_reason, expected["stopped_reason"])
        self.assertEqual(result.spent_cost, Decimal(expected["spent_cost"]))

    def test_invalid_configuration_is_rejected(self):
        with self.assertRaises(BudgetConfigurationError):
            run_with_budget([], FakeTransport(), ESTIMATOR, max_calls=-1)
        with self.assertRaises(BudgetConfigurationError):
            TokenPrice(Decimal("-1"), Decimal("0"))
        with self.assertRaises(BudgetConfigurationError):
            UsageEstimate(True, 0)

    def test_empty_requests_without_price_report_cost_unavailable(self):
        result = run_with_budget([], FakeTransport(), ESTIMATOR, max_calls=1, price=None)
        self.assertEqual(result.calls, 0)
        self.assertIsNone(result.spent_cost)
        self.assertEqual(result.cost_status, "unavailable")

    def test_boolean_token_counts_are_not_accepted_as_usage(self):
        transport = FakeTransport(
            [{"output": "bad-usage", "usage": {"prompt_tokens": True, "completion_tokens": True}}]
        )
        result = run_with_budget(
            [1, 2], transport, ESTIMATOR, max_calls=10, max_cost="0.01", price=PRICE
        )
        self.assertEqual(result.calls, 1)
        self.assertEqual(result.cost_status, "unavailable")
        self.assertEqual(result.results[0]["cost"], None)
        self.assertEqual(result.stopped_reason, "usage_unavailable")
        self.assertEqual(result.unrun, [2])
        with self.assertRaises(ValueError):
            PRICE.cost(True, 0)


if __name__ == "__main__":
    unittest.main()
