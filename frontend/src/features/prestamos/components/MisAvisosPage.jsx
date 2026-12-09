import { CheckCheck, RotateCw } from "lucide-react";
import { useAvisos } from "../hooks/AvisosContext.js";
import { TIPOS_AVISO } from "../servicios/avisos.js";
import { fechaCorta } from "../../../shared/lib/fechas.js";
import { cn } from "../../../shared/lib/utils.js";
import { Aviso } from "../../../shared/ui/aviso.jsx";
import { Button } from "../../../shared/ui/button.jsx";
import { CabeceraPagina } from "../../../shared/ui/pagina.jsx";

export default function MisAvisosPage() {
  const { datos, cargando, error, recargar, noLeidos, ocupado, mensaje, marcar } = useAvisos();
  const bloqueado = cargando || ocupado;
  const fallo = error || (mensaje?.tipo === "error" ? mensaje.texto : "");
  return <section aria-labelledby="avisos-titulo">
    <CabeceraPagina id="avisos-titulo" titulo="Mis avisos" acciones={<>
      <Button variant="outline" size="sm" disabled={bloqueado} onClick={recargar}><RotateCw aria-hidden="true" />Actualizar</Button>
      <Button size="sm" disabled={bloqueado || !noLeidos} onClick={() => marcar()}><CheckCheck aria-hidden="true" />Marcar todos como leídos</Button>
    </>}><p>Consulta tus préstamos, vencimientos, devoluciones y reservas disponibles.</p></CabeceraPagina>

    {fallo && <Aviso tipo="error" className="mb-4 break-words"><p role="alert">{fallo}</p>
      {error && <Button variant="outline" size="sm" className="mt-3" onClick={recargar}>Reintentar</Button>}</Aviso>}
    {mensaje?.tipo === "exito" && <Aviso tipo="exito" role="status" className="mb-4"><p>{mensaje.texto}</p></Aviso>}
    <p role="status" className="mb-4 text-sm text-muted-foreground empty:hidden">
      {ocupado ? "Marcando avisos…" : cargando ? "Cargando avisos…" : datos ? `${noLeidos} ${noLeidos === 1 ? "aviso sin leer" : "avisos sin leer"}.` : ""}
    </p>
    <div aria-busy={bloqueado}>
      {datos && datos.length === 0 && !cargando && <p className="rounded-[14px] border border-dashed border-border px-5 py-8 text-center text-muted-foreground">Todavía no tienes avisos.</p>}
      {datos && datos.length > 0 && <ul aria-label="Mis avisos" className="m-0 grid list-none gap-3 p-0">
        {datos.map((aviso) => <li key={aviso.id} className="min-w-0">
          <article id={`aviso-${aviso.id}`} aria-labelledby={`aviso-titulo-${aviso.id}`} className={cn(
            "min-w-0 rounded-[14px] border bg-card p-4 sm:p-5", aviso.leido ? "border-border" : "border-primary/60")}>
            <header className="flex flex-wrap items-start justify-between gap-3">
              <h2 id={`aviso-titulo-${aviso.id}`} className="m-0 text-lg font-bold">{TIPOS_AVISO[aviso.tipo]}</h2>
              <span className={cn("rounded-full px-3 py-1 text-[13px] font-bold", aviso.leido ? "bg-muted text-muted-foreground" : "bg-primary/15 text-primary-text")}>{aviso.leido ? "Leído" : "No leído"}</span>
            </header>
            <p className="my-3 break-words">{aviso.mensaje}</p>
            <footer className="flex flex-wrap items-center justify-between gap-3">
              <time dateTime={aviso.fecha} className="text-[13px] text-muted-foreground">{fechaCorta(aviso.fecha)} · {aviso.fecha.slice(11, 16)}</time>
              {!aviso.leido && <Button variant="outline" size="sm" disabled={bloqueado} onClick={() => marcar(aviso.id)}>Marcar como leído</Button>}
            </footer>
          </article>
        </li>)}
      </ul>}
    </div>
  </section>;
}
