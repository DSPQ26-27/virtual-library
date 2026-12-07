import { CircleAlert, RotateCw } from "lucide-react";
import { formatDueDate } from "../servicios/loans.js";
import { usePrestamos } from "../hooks/usePrestamos.js";
import { fechaCorta, plazoPrestamo } from "../../../shared/lib/fechas.js";
import { cn } from "../../../shared/lib/utils.js";
import PortadaGenerada from "../../catalogo/components/PortadaGenerada.jsx";
import { Button } from "../../../shared/ui/button.jsx";
import { Aviso } from "../../../shared/ui/aviso.jsx";

const MAX_PRESTAMOS = 5;
const MAX_RENOVACIONES = 2;

/** Contador grande de la tarjeta: días que quedan o días de retraso. */
function Contador({ plazo, vencimiento }) {
  const { dias, estado } = plazo;
  const color = estado === "vencido" ? "text-destructive-text" : estado === "pronto" ? "text-primary" : "text-foreground";
  let numero = dias === null ? "—" : String(Math.abs(dias));
  let texto = Math.abs(dias) === 1 ? "día" : "días";
  if (dias === 0) { numero = "Hoy"; texto = "vence hoy"; }
  else if (estado === "vencido") texto = Math.abs(dias) === 1 ? "día de retraso" : "días de retraso";
  return (
    <div aria-hidden="true" className="min-w-0">
      <p className={cn("m-0 font-serif text-[50px] leading-none", color)}>{numero}</p>
      <p className={cn("m-0 font-bold", estado === "vencido" && "text-destructive-text")}>{texto}</p>
      <p className="mt-1 mb-0 text-[13px] text-subtle-foreground">
        {estado === "vencido" ? "venció" : "vence"} el {fechaCorta(vencimiento, { conAnio: false })}
      </p>
    </div>
  );
}

function TarjetaActiva({ prestamo, confirmando, setConfirmando, procesar, enviando, bloqueado }) {
  const plazo = plazoPrestamo(prestamo);
  const restantes = MAX_RENOVACIONES - prestamo.numeroRenovaciones;
  const sinRenovaciones = prestamo.numeroRenovaciones >= MAX_RENOVACIONES;
  const pidiendo = confirmando?.id === prestamo.id ? confirmando.accion : null;

  return (
    <article className={cn(
      "mis-prestamos__tarjeta flex h-full flex-col gap-3.5 rounded-[14px] bg-card p-[18px]",
      plazo.estado === "vencido" && "ring-2 ring-destructive",
      plazo.estado === "pronto" && "ring-2 ring-primary"
    )}>
      <div className="flex gap-4">
        <PortadaGenerada titulo={prestamo.titulo} className="w-24 shrink-0 rounded-[5px] shadow-none" />
        <Contador plazo={plazo} vencimiento={prestamo.fechaVencimiento} />
      </div>

      <h3 className="m-0 text-base leading-snug font-bold break-words">{prestamo.titulo}</h3>

      <div aria-hidden="true" className="h-1.5 rounded-full bg-[#343944]">
        <div className={cn("h-1.5 rounded-full",
          plazo.estado === "vencido" ? "bg-destructive" : plazo.estado === "pronto" ? "bg-primary" : "bg-foreground")}
          style={{ width: `${plazo.progreso}%` }} />
      </div>

      <div className="grid gap-0.5 text-[13px] text-muted-foreground [&_strong]:font-semibold [&_strong]:text-subtle-foreground">
        <p className="m-0"><strong>Fecha de préstamo:</strong> {formatDueDate(prestamo.fechaPrestamo)}</p>
        <p className={cn("m-0", plazo.estado === "vencido" && "font-bold text-destructive-text")}>
          <strong>Fecha de vencimiento:</strong> {formatDueDate(prestamo.fechaVencimiento)}
        </p>
        <p className="m-0"><strong>Estado:</strong> {prestamo.estado}</p>
        <p className="m-0"><strong>Renovaciones utilizadas:</strong> {prestamo.numeroRenovaciones} de 2</p>
        <p className="m-0"><strong>Renovaciones restantes:</strong> {restantes}</p>
        {prestamo.numeroRenovaciones === 2 && <p className="m-0">No quedan renovaciones disponibles.</p>}
      </div>

      {pidiendo ? (
        <div className="mis-prestamos__acciones mt-auto grid gap-2 rounded-xl border border-border bg-background/40 p-3">
          <p className="m-0 text-sm">
            {pidiendo === "renovar" ? `¿Renovar «${prestamo.titulo}» por 30 días?` : `¿Devolver «${prestamo.titulo}»?`}
          </p>
          <div className="flex flex-wrap gap-2">
            <Button size="sm" disabled={enviando} onClick={() => procesar(prestamo, pidiendo)}>
              {pidiendo === "renovar" ? (enviando ? "Renovando…" : "Sí, renovar") : (enviando ? "Devolviendo…" : "Sí, devolver")}
            </Button>
            <Button size="sm" variant="ghost" disabled={enviando} onClick={() => setConfirmando(null)}>Cancelar</Button>
          </div>
        </div>
      ) : (
        <div className="mis-prestamos__acciones mt-auto flex gap-2">
          <Button className="flex-1 px-3" variant={plazo.estado === "pronto" && !bloqueado ? "default" : "secondary"}
            disabled={enviando || sinRenovaciones}
            onClick={() => setConfirmando({ id: prestamo.id, accion: "renovar" })}
            aria-label={`Renovar préstamo «${prestamo.titulo}»`}>
            {sinRenovaciones ? "Sin renovaciones" : "Renovar"}
          </Button>
          <Button className="flex-1 px-3" variant="outline" disabled={enviando}
            onClick={() => setConfirmando({ id: prestamo.id, accion: "devolver" })}
            aria-label={`Devolver «${prestamo.titulo}»`}>
            Devolver
          </Button>
        </div>
      )}
    </article>
  );
}

function FilaHistorial({ prestamo }) {
  return (
    <article className="mis-prestamos__tarjeta flex items-center gap-4 rounded-[14px] bg-card px-4 py-3">
      <PortadaGenerada titulo={prestamo.titulo} variante="miniatura" className="w-10 shrink-0" />
      <div className="grid min-w-0 flex-1 gap-x-6 gap-y-0.5 text-[13px] text-muted-foreground sm:grid-cols-[minmax(0,1.6fr)_repeat(3,minmax(0,1fr))] sm:items-center [&_strong]:font-semibold [&_strong]:text-subtle-foreground">
        <h3 className="m-0 text-[15px] font-bold break-words text-foreground">{prestamo.titulo}</h3>
        <p className="m-0"><strong>Fecha de préstamo:</strong> {formatDueDate(prestamo.fechaPrestamo)}</p>
        {prestamo.estado === "DEVUELTO"
          ? <p className="m-0"><strong>Fecha de devolución:</strong> {formatDueDate(prestamo.fechaDevolucion)}</p>
          : <span aria-hidden="true" className="hidden sm:block" />}
        <p className="m-0"><strong>Estado:</strong> {prestamo.estado}</p>
      </div>
    </article>
  );
}

/** Aviso de préstamo vencido: bloquea pedir y renovar hasta devolverlo (US12). */
function AvisoVencidos({ vencidos }) {
  if (!vencidos.length) return null;
  const varios = vencidos.length > 1;
  return (
    <section aria-labelledby="aviso-vencido-titulo"
      className="mb-6 flex gap-3 rounded-[14px] border border-destructive/60 bg-destructive-surface px-5 py-4 text-destructive-text">
      <CircleAlert aria-hidden="true" className="mt-1 size-5 shrink-0" />
      <div className="min-w-0">
        <h2 id="aviso-vencido-titulo" className="m-0 text-base font-extrabold">
          {varios ? `Tienes ${vencidos.length} préstamos vencidos` : "Tienes un préstamo vencido"}
        </h2>
        <p className="mt-1 mb-2 text-sm text-foreground/90">
          Hasta que {varios ? "los devuelvas" : "lo devuelvas"} no podrás pedir más libros ni renovar tus préstamos.
        </p>
        <ul className="m-0 grid list-none gap-0.5 p-0 text-sm">
          {vencidos.map(({ prestamo, plazo }) => (
            <li key={prestamo.id}>
              <strong>«{prestamo.titulo}»</strong> venció el {formatDueDate(prestamo.fechaVencimiento)}
              {" "}({Math.abs(plazo.dias) === 1 ? "hace 1 día" : `hace ${Math.abs(plazo.dias)} días`})
            </li>
          ))}
        </ul>
      </div>
    </section>
  );
}

/** Resumen lateral: préstamos en uso sobre el máximo de 5. */
function Cupo({ activos, vencidos }) {
  const usados = Math.min(activos, MAX_PRESTAMOS);
  return (
    <div className="rounded-xl bg-card p-4">
      <p className="m-0 text-[13px] text-subtle-foreground">Tu cupo</p>
      <p className="mt-0.5 mb-2.5 text-[26px] font-extrabold">
        {activos} <span className="text-[15px] text-subtle-foreground">de {MAX_PRESTAMOS}</span>
      </p>
      <div aria-hidden="true" className="grid grid-cols-5 gap-1">
        {Array.from({ length: MAX_PRESTAMOS }, (_, index) => (
          <span key={index} className={cn("h-1.5 rounded-full", index < usados ? (vencidos ? "bg-destructive" : "bg-primary") : "bg-[#343944]")} />
        ))}
      </div>
      <p className={cn("mt-2.5 mb-0 text-[13px]", vencidos ? "font-semibold text-destructive-text" : "text-muted-foreground")}>
        {vencidos
          ? "Con préstamos vencidos no puedes pedir más."
          : activos >= MAX_PRESTAMOS ? "Has llegado al máximo de préstamos." : `Sin retrasos. Puedes pedir ${MAX_PRESTAMOS - activos} más.`}
      </p>
    </div>
  );
}

function resumen(activos) {
  if (!activos.length) return "Ahora mismo no tienes libros prestados.";
  const proximo = activos.map(plazoPrestamo).filter(({ dias }) => dias !== null && dias >= 0).sort((a, b) => a.dias - b.dias)[0];
  const contigo = activos.length === 1 ? "Un libro contigo." : `${activos.length} libros contigo.`;
  if (!proximo) return contigo;
  if (proximo.dias === 0) return `${contigo} Uno vence hoy.`;
  if (proximo.dias === 1) return `${contigo} El próximo vence mañana.`;
  return `${contigo} El próximo vence en ${proximo.dias} días.`;
}

/** embebida: dentro de «Mi biblioteca» (títulos un nivel más abajo). */
export default function MisPrestamosPage({ embebida = false }) {
  const { datos, cargando, error, recargar, confirmando, setConfirmando, enviando, aviso, procesar } = usePrestamos();

  const Titulo = embebida ? "h2" : "h1";
  const Seccion = embebida ? "h3" : "h2";
  const ready = datos !== null;
  const activos = ready ? datos.activos : [];
  const vencidos = activos.map((prestamo) => ({ prestamo, plazo: plazoPrestamo(prestamo) }))
    .filter(({ plazo }) => plazo.estado === "vencido");

  return <section className="mis-prestamos grid gap-8 lg:grid-cols-[220px_minmax(0,1fr)]" aria-labelledby="mis-prestamos-titulo">
    <aside className="order-last lg:order-none" aria-label="Resumen de tus préstamos">
      {ready && <Cupo activos={activos.length} vencidos={vencidos.length > 0} />}
      <p className="mt-4 mb-0 text-[13px] leading-relaxed text-subtle-foreground">
        Cada préstamo dura 30 días y se puede renovar 2 veces. Máximo {MAX_PRESTAMOS} a la vez.
      </p>
    </aside>

    <div className="min-w-0">
      <header className="mis-prestamos__cabecera mb-6 flex flex-wrap items-end justify-between gap-4">
        <div className="min-w-0">
          <Titulo id="mis-prestamos-titulo" className="m-0 font-serif text-[clamp(2.25rem,5vw,3.25rem)] leading-[1.02] font-normal">Mis préstamos</Titulo>
          {ready && <p className="mt-1.5 mb-0 text-muted-foreground">{resumen(activos)}</p>}
        </div>
        <Button variant="outline" size="sm" onClick={recargar} disabled={cargando || enviando}>
          <RotateCw aria-hidden="true" />{error ? "Reintentar" : "Actualizar"}
        </Button>
      </header>

      {cargando && <p role="status" className="text-muted-foreground">Cargando préstamos…</p>}
      {error && <Aviso tipo="error" className="mb-4"><p role="alert" className="mis-prestamos__error">{error}</p></Aviso>}
      {aviso.message && (
        <Aviso tipo={aviso.kind === "error" ? "error" : "exito"} className="mb-4">
          <p role={aviso.kind === "error" ? "alert" : "status"} className={aviso.kind === "error" ? "mis-prestamos__error" : ""}>{aviso.message}</p>
        </Aviso>
      )}

      {ready && <>
        <AvisoVencidos vencidos={vencidos} />

        <section aria-labelledby="prestamos-activos">
          <Seccion id="prestamos-activos" className="mt-0 mb-3 text-lg font-extrabold">Préstamos activos</Seccion>
          {activos.length === 0
            ? <p className="rounded-[14px] border border-dashed border-border px-5 py-8 text-center text-muted-foreground">No tienes préstamos activos.</p>
            : <ul className="m-0 grid list-none gap-5 p-0 sm:grid-cols-2 xl:grid-cols-3">
              {activos.map((prestamo) => (
                <li key={prestamo.id} className="min-w-0">
                  <TarjetaActiva prestamo={prestamo} confirmando={confirmando} setConfirmando={setConfirmando}
                    procesar={procesar} enviando={enviando} bloqueado={vencidos.length > 0} />
                </li>
              ))}
            </ul>}
        </section>

        <section aria-labelledby="prestamos-historial" className="mt-10">
          <Seccion id="prestamos-historial" className="mt-0 mb-3 text-lg font-extrabold">Historial</Seccion>
          {datos.historial.length === 0
            ? <p className="text-muted-foreground">Todavía no tienes devoluciones.</p>
            : <ul className="m-0 grid list-none gap-2 p-0">
              {datos.historial.map((prestamo) => (
                <li key={prestamo.id}><FilaHistorial prestamo={prestamo} /></li>
              ))}
            </ul>}
        </section>
      </>}
    </div>
  </section>;
}
