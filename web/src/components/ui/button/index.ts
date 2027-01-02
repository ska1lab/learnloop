import { cva, type VariantProps } from 'class-variance-authority'

export { default as Button } from './Button.vue'

export const buttonVariants = cva(
  "inline-flex shrink-0 cursor-pointer items-center justify-center gap-1.5 whitespace-nowrap rounded-[6px] font-[var(--font-ui)] text-[13px] font-medium transition-[background-color,color,border-color,filter] outline-none focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/40 disabled:pointer-events-none disabled:opacity-45 aria-invalid:border-destructive aria-invalid:ring-destructive/20 [&_svg]:pointer-events-none [&_svg]:shrink-0 [&_svg:not([class*='size-'])]:size-4",
  {
    variants: {
      variant: {
        default: 'bg-primary text-primary-foreground unslop-primary-btn',
        destructive:
          'border border-destructive/80 bg-destructive text-destructive-foreground hover:brightness-95',
        outline:
          'border border-border bg-card text-foreground hover:bg-surface-column hover:border-[var(--line-deep)]',
        secondary: 'bg-secondary text-secondary-foreground hover:bg-surface-active',
        ghost: 'text-foreground hover:bg-surface-active',
        link: 'text-primary underline-offset-4 hover:underline',
      },
      size: {
        default: 'h-9 px-3.5 py-2 has-[>svg]:px-3',
        sm: 'h-8 gap-1.5 rounded-[6px] px-3 text-[12.5px] has-[>svg]:px-2.5',
        lg: 'h-10 rounded-[6px] px-5 has-[>svg]:px-4',
        icon: 'size-9',
        'icon-sm': 'size-8',
      },
    },
    defaultVariants: {
      variant: 'default',
      size: 'default',
    },
  },
)

export type ButtonVariants = VariantProps<typeof buttonVariants>
