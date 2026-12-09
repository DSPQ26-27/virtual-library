import { useEffect, useRef, useState } from "react";
import { useLocation } from "react-router";
import { AvisosContext } from "../hooks/AvisosContext.js";
import { alCambiarAvisos, getAvisos, marcarAvisoLeido, marcarTodosAvisosLeidos } from "../servicios/avisos.js";
import { usePeticion } from "../../../shared/servicios/usePeticion.js";

/** Una consulta compartida por contador y lista; AppLayout la monta con la identidad del estudiante como key. */
export default function AvisosProvider({ children }) {
  const { key } = useLocation();
  const listado = usePeticion((signal) => getAvisos({ signal }), [key], { conservarDatos: true });
  const [ocupado, setOcupado] = useState(false);
  const [mensaje, setMensaje] = useState(null);
  const operacion = useRef(null);
  const { recargar } = listado;
  useEffect(() => {
    const actualizar = () => { if (!operacion.current && document.visibilityState === "visible") recargar(); };
    const intervalo = setInterval(actualizar, 30_000);
    window.addEventListener("focus", actualizar);
    const cancelar = alCambiarAvisos(recargar);
    return () => { clearInterval(intervalo); window.removeEventListener("focus", actualizar); cancelar(); operacion.current?.abort(); };
  }, [recargar]);

  async function marcar(id) {
    if (operacion.current || listado.cargando || !listado.datos) return;
    const controller = new AbortController(); operacion.current = controller;
    setOcupado(true); setMensaje(null);
    try {
      if (id === undefined) await marcarTodosAvisosLeidos({ signal: controller.signal });
      else await marcarAvisoLeido(id, { signal: controller.signal });
      if (controller.signal.aborted) return;
      setMensaje({ tipo: "exito", texto: id === undefined ? "Todos tus avisos están marcados como leídos." : "Aviso marcado como leído." });
      recargar();
    } catch (error) {
      if (!controller.signal.aborted && error.status !== 401)
        setMensaje({ tipo: "error", texto: error.message || "No se ha podido marcar el aviso." });
    } finally {
      operacion.current = null;
      if (!controller.signal.aborted) setOcupado(false);
    }
  }

  return <AvisosContext.Provider value={{ ...listado, ocupado, mensaje, marcar,
    noLeidos: listado.datos?.filter((aviso) => !aviso.leido).length ?? null,
    recargar: () => { setMensaje(null); recargar(); },
  }}>{children}</AvisosContext.Provider>;
}
