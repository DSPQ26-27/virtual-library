import { cva } from "class-variance-authority";
import { CircleAlert, CircleCheck, Info } from "lucide-react";
import { cn } from "../lib/utils.js";

// Mensaje de estado (equivale al Alert de shadcn/ui). No lleva role: el contenedor que lo
// muestra decide si es role="alert" o role="status", como ya hacían las pantallas.
const variantes = cva("flex items-start gap-3 rounded-xl border px-4 py-3 text-[15px] leading-snug", {
  variants: {
    tipo: {
      info: "border-border bg-card text-foreground",
      exito: "border-success-text/30 bg-success-surface text-success-text",
      error: "border-destructive/50 bg-destructive-surface text-destructive-text",
    },
  },
  defaultVariants: { tipo: "info" },
});

const ICONOS = { info: Info, exito: CircleCheck, error: CircleAlert };

export function Aviso({ tipo = "info", className, children, ...props }) {
  const Icono = ICONOS[tipo];
  return (
    <div className={cn(variantes({ tipo }), className)} {...props}>
      <Icono aria-hidden="true" className="mt-0.5 size-[18px] shrink-0" />
      <div className="min-w-0 [&>p]:m-0">{children}</div>
    </div>
  );
}
