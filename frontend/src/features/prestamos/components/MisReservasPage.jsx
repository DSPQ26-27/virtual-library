import { useRef, useState } from "react";
import { Link } from "react-router";
import { RotateCw } from "lucide-react";
import { cancelWaitlist, getMyWaitlist } from "../servicios/waitlist.js";
import { formatDueDate } from "../servicios/loans.js";
import { cn } from "../../../shared/lib/utils.js";
import PortadaGenerada from "../../catalogo/components/PortadaGenerada.jsx";
import { Button } from "../../../shared/ui/button.jsx";
import { buttonVariants } from "../../../shared/ui/button-variants.js";
import { Aviso } from "../../../shared/ui/aviso.jsx";
import { usePeticion } from "../../../shared/servicios/usePeticion.js";

const ESTILO_ESTADO = {
  PENDIENTE: "bg-muted text-foreground",
  ASIGNADA: "bg-primary text-primary-foreground",
  CANCELADA: "bg-transparent text-subtle-foreground ring-1 ring-border",
};

/** embebida: dentro de «Mi biblioteca» (títulos un nivel más abajo). */
export default function MisReservasPage({ embebida = false }) {
  const reservas = usePeticion((signal) => getMyWaitlist({ signal }), []);
  const items = reservas.datos ?? [];
  const [busy, setBusy] = useState(null);
  const [notice, setNotice] = useState("");
  const sending = useRef(false);

  const actualizar = reservas.recargar;

  async function cancelar(id) {
    if (sending.current) return;
    sending.current = true;
    setBusy(id);
    setNotice("");
    try {
      await cancelWaitlist(id);
      setNotice("Solicitud cancelada.");
    } catch (error) {
      if (error.status === 401) return; // el cliente HTTP ya ha cerrado la sesión
      setNotice(error.message);
    } finally {
      sending.current = false;
      setBusy(null);
      actualizar();
    }
  }

  const Titulo = embebida ? "h2" : "h1";

  return (
    <section className="catalogo reservas" aria-labelledby="reservas-titulo">
      <header className="catalogo__cabecera mb-5 flex flex-wrap items-end justify-between gap-4">
        <div className="min-w-0">
          <Titulo id="reservas-titulo" className="m-0 font-serif text-[clamp(2.25rem,5vw,3.25rem)] leading-[1.02] font-normal">Mis reservas</Titulo>
          <p className="mt-1.5 mb-0 text-muted-foreground">Tu lugar en la lista de espera de los libros que están prestados. Se asignan por orden de llegada.</p>
        </div>
        <Button variant="outline" size="sm" className="catalogo__actualizar"
          disabled={reservas.cargando || busy !== null} onClick={actualizar}>
          <RotateCw aria-hidden="true" />Actualizar
        </Button>
      </header>
      <p role="status" className="mt-0 mb-4 text-sm text-muted-foreground empty:hidden">{notice}</p>
      {reservas.cargando && <p role="status" className="text-muted-foreground">Cargando reservas…</p>}
      {reservas.error && <Aviso tipo="error" className="mb-4"><p role="alert">{reservas.error}</p></Aviso>}
      {reservas.datos && items.length === 0 && (
        <p className="rounded-[14px] border border-dashed border-border px-5 py-8 text-center text-muted-foreground">No tienes solicitudes de reserva.</p>
      )}
      <ul className="catalogo__lista m-0 grid list-none gap-2 p-0 empty:hidden">
        {items.map((item) => (
          <li key={item.id}>
            <article className="catalogo__libro flex flex-wrap items-center gap-x-[18px] gap-y-3 rounded-[14px] bg-card px-[18px] py-4">
              <PortadaGenerada titulo={item.titulo} variante="miniatura" className="w-11 shrink-0" />
              <div className="min-w-0 flex-[1_1_220px]">
                <h3 className="m-0 text-base font-bold break-words">{item.titulo}</h3>
                <p className="m-0 text-[13px] text-subtle-foreground">Solicitada el {formatDueDate(item.fechaSolicitud)}</p>
              </div>
              <p className={cn("m-0 rounded-full px-3 py-1 text-[13px] font-bold", ESTILO_ESTADO[item.estado] ?? ESTILO_ESTADO.PENDIENTE)}>
                Estado: {item.estado}
              </p>
              {item.estado === "PENDIENTE" && (
                <Button variant="outline" size="sm" disabled={busy !== null}
                  onClick={() => cancelar(item.id)} aria-label={`Cancelar reserva de «${item.titulo}»`}>
                  {busy === item.id ? "Cancelando…" : "Cancelar reserva"}
                </Button>
              )}
              {item.estado === "ASIGNADA" && (
                <Link to="/mis-prestamos" className={buttonVariants({ size: "sm" })}>Consultar préstamo asignado</Link>
              )}
            </article>
          </li>
        ))}
      </ul>
    </section>
  );
}
