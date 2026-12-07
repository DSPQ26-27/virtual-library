import { cn } from "../lib/utils.js";

// Campos de formulario al estilo shadcn/ui (Label, Input, Textarea y Select nativo).

const campo =
  "w-full min-w-0 rounded-[10px] border border-input bg-card px-3.5 text-base text-foreground placeholder:text-subtle-foreground transition-colors hover:border-[#4d5361] focus-visible:border-primary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary/40 disabled:cursor-not-allowed disabled:opacity-60 aria-invalid:border-destructive aria-invalid:ring-destructive/30";

export function Label({ className, ...props }) {
  return <label className={cn("block text-sm font-bold text-foreground", className)} {...props} />;
}

export function Input({ className, ...props }) {
  return <input className={cn(campo, "h-12", className)} {...props} />;
}

export function Textarea({ className, ...props }) {
  return <textarea className={cn(campo, "min-h-32 py-3 leading-relaxed", className)} {...props} />;
}

export function Select({ className, children, ...props }) {
  return (
    <span className="relative block min-w-0">
      <select className={cn(campo, "h-12 cursor-pointer appearance-none pr-10", className)} {...props}>
        {children}
      </select>
      <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2"
        className="pointer-events-none absolute top-1/2 right-3.5 size-4 -translate-y-1/2 text-muted-foreground">
        <path d="m6 9 6 6 6-6" />
      </svg>
    </span>
  );
}

/** Texto de ayuda bajo un campo. */
export function Ayuda({ className, ...props }) {
  return <small className={cn("mt-1.5 block text-[13px] text-muted-foreground", className)} {...props} />;
}

/** Error junto a un campo. */
export function ErrorCampo({ className, ...props }) {
  return <p className={cn("mt-1.5 text-[13px] font-semibold text-destructive-text", className)} {...props} />;
}
