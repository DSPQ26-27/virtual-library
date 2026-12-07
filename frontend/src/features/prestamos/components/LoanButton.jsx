import { useRef, useState } from "react";
import { requestLoan } from "../servicios/loans.js";
import { cn } from "../../../shared/lib/utils.js";
import { Button } from "../../../shared/ui/button.jsx";

/**
 * Pedir el préstamo de un libro, con confirmación (#59).
 * El resultado (éxito o error) lo muestra la pantalla que lo usa con onLoaned y onError.
 * grande: versión de la ficha del libro; si no, la compacta de las tarjetas del catálogo.
 */
export default function LoanButton({ book, onLoaned, onError, grande = false }) {
  const [phase, setPhase] = useState("idle"); // idle | confirming | sending
  const sending = useRef(false);

  async function pedir() {
    if (sending.current) return; // evita una segunda petición mientras se procesa la primera
    sending.current = true;
    setPhase("sending");
    try {
      const prestamo = await requestLoan(book.id);
      onLoaned(prestamo, book);
    } catch (error) {
      onError(error, book);
    } finally {
      sending.current = false;
      setPhase("idle");
    }
  }

  if (!book.disponible) return null;

  const tamano = grande ? "lg" : "sm";

  if (phase === "idle") {
    return (
      <div className="catalogo__gestion">
        <Button size={tamano} variant={grande ? "default" : "secondary"} className={cn(!grande && "w-full")}
          aria-label={`Pedir préstamo de «${book.titulo}»`}
          onClick={() => setPhase("confirming")}>
          {grande ? "Pedir prestado" : "Pedir préstamo"}
        </Button>
      </div>
    );
  }

  return (
    <div className={cn("catalogo__gestion grid gap-2 rounded-xl border border-border bg-card p-3", grande && "max-w-md p-4")}>
      <p className="catalogo__confirmacion m-0 text-sm" role="alert">
        ¿Pedir «{book.titulo}»? Tendrás 30 días para devolverlo.
      </p>
      <div className="flex flex-wrap gap-2">
        <Button size="sm" disabled={phase === "sending"} onClick={pedir}>
          {phase === "sending" ? "Solicitando…" : "Sí, pedir"}
        </Button>
        <Button size="sm" variant="outline" disabled={phase === "sending"} onClick={() => setPhase("idle")}>
          Cancelar
        </Button>
      </div>
    </div>
  );
}
