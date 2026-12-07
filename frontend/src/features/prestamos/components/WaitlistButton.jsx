import { useRef, useState } from "react";
import { joinWaitlist } from "../servicios/waitlist.js";
import { cn } from "../../../shared/lib/utils.js";
import { Button } from "../../../shared/ui/button.jsx";

export default function WaitlistButton({ book, grande = false }) {
  const [state, setState] = useState({ phase: "idle", message: "" });
  const sending = useRef(false);

  async function apuntarse() {
    if (sending.current) return;
    sending.current = true;
    setState({ phase: "sending", message: "" });
    try {
      await joinWaitlist(book.id);
      setState({ phase: "done", message: "Te has apuntado. Puedes consultar la solicitud en Mis reservas." });
    } catch (error) {
      if (error.status === 401) return; // el cliente HTTP ya ha cerrado la sesión
      setState({ phase: "error", message: error.message });
    } finally {
      sending.current = false;
    }
  }

  if (book.disponible) return null;
  return (
    <div className="catalogo__gestion grid gap-1.5">
      <Button variant="outline" size={grande ? "lg" : "sm"} onClick={apuntarse}
        className={cn(grande ? "justify-self-start" : "h-auto min-h-9 w-full py-1.5 whitespace-normal")}
        disabled={state.phase === "sending" || state.phase === "done"}
        aria-label={`Apuntarme a la lista de espera de «${book.titulo}»`}>
        {state.phase === "sending" ? "Enviando…" : "Apuntarme a la lista de espera"}
      </Button>
      <p role={state.phase === "error" ? "alert" : "status"}
        className={cn("m-0 text-[13px] empty:hidden", state.phase === "error" ? "text-destructive-text" : "text-success-text")}>
        {state.message}
      </p>
    </div>
  );
}
