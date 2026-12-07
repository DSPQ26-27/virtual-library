import { useEffect, useRef, useState } from "react";
import { formatDueDate, getMyLoans, renewLoan, returnLoan } from "../servicios/loans.js";
import { usePeticion } from "../../../shared/servicios/usePeticion.js";

/**
 * Lógica de «Mis préstamos», separada de su presentación (#108): carga de GET /api/prestamos/mios
 * y renovación o devolución de un préstamo (una operación a la vez; después se recarga la lista).
 */
export function usePrestamos() {
  const prestamos = usePeticion((signal) => getMyLoans({ signal }), []);
  const [confirmando, setConfirmando] = useState(null);
  const [enviando, setEnviando] = useState(false);
  const [aviso, setAviso] = useState({ kind: "", message: "" });
  const ocupado = useRef(false);
  const mounted = useRef(false);

  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);

  async function procesar(prestamo, accion) {
    if (ocupado.current) return;
    ocupado.current = true;
    setEnviando(true);
    setAviso({ kind: "", message: "" });
    try {
      const resultado = await (accion === "renovar" ? renewLoan(prestamo.id) : returnLoan(prestamo.id));
      if (!mounted.current) return;
      setAviso({ kind: "success", message: accion === "renovar"
        ? `Préstamo de «${prestamo.titulo}» renovado hasta el ${formatDueDate(resultado.fechaVencimiento)}.`
        : `Devolución de «${prestamo.titulo}» registrada el ${formatDueDate(resultado.fechaDevolucion)}.` });
    } catch (error) {
      if (!mounted.current) return;
      if (error.status === 401) return; // el cliente HTTP ya ha cerrado la sesión
      setAviso({ kind: "error", message: error.message || "No se ha podido confirmar la operación." });
    } finally {
      if (mounted.current) {
        setConfirmando(null);
        prestamos.recargar();
        setEnviando(false);
      }
      ocupado.current = false;
    }
  }

  return {
    datos: prestamos.datos,
    cargando: prestamos.cargando,
    error: prestamos.error,
    recargar: prestamos.recargar,
    confirmando,
    setConfirmando,
    enviando,
    aviso,
    procesar,
  };
}
