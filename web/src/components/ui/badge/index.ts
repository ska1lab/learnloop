import { cva, type VariantProps } from 'class-variance-authority'

export { default as Badge } from './Badge.vue'

export const badgeVariants = cva(
  'inline-flex w-fit shrink-0 items-center justify-center gap-1 overflow-hidden whitespace-nowrap rounded-[4px] border px-1.5 py-0.5 font-[var(--font-ui)] text-[11px] leading-[14px] font-medium transition-colors [&_svg]:pointer-events-none [&_svg]:size-3',
  {
    variants: {
      variant: {
        default: 'border-transparent bg-primary text-primary-foreground',
        secondary: 'border-transparent bg-surface-chip text-[var(--ink-2)]',
        destructive: 'border-transparent bg-status-bad-bg text-status-bad',
        outline: 'border-border bg-card text-[var(--ink-2)]',
        accent: 'border-transparent bg-status-track-bg text-status-track',
        ok: 'border-transparent bg-status-ok-bg text-status-ok',
        wait: 'border-transparent bg-status-wait-bg text-status-wait',
        bad: 'border-transparent bg-status-bad-bg text-status-bad',
        track: 'border-transparent bg-status-track-bg text-status-track',
      },
    },
    defaultVariants: {
      variant: 'default',
    },
  },
)

export type BadgeVariants = VariantProps<typeof badgeVariants>
