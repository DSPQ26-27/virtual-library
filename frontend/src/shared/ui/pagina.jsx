import { cn } from "../lib/utils.js";

/** Cabecera de página: título en serif, texto opcional y acciones a la derecha. */
export function CabeceraPagina({ id, titulo, children, acciones, as: Titulo = "h1", className }) {
  return (
    <header className={cn("mb-6 flex flex-wrap items-end justify-between gap-4", className)}>
      <div className="min-w-0">
        <Titulo id={id} className="m-0 font-serif text-[clamp(2.25rem,5vw,3.25rem)] leading-[1.02] font-normal">
          {titulo}
        </Titulo>
        {children && <div className="mt-1.5 text-muted-foreground [&>p]:m-0">{children}</div>}
      </div>
      {acciones && <div className="flex flex-wrap items-center gap-2">{acciones}</div>}
    </header>
  );
}

/** Mensaje de pantalla para estados sin contenido: sin permiso, cargando sesión, no encontrado. */
export function PanelMensaje({ titulo, children, role, className }) {
  return (
    <section role={role} className={cn("mx-auto max-w-xl rounded-2xl border border-border bg-card px-6 py-8 text-center", className)}>
      {titulo && <h2 className="m-0 font-serif text-3xl font-normal">{titulo}</h2>}
      <div className="mt-2 text-muted-foreground [&_a]:font-bold [&_a]:text-primary-text [&>p]:my-2">{children}</div>
    </section>
  );
}
