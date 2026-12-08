import { useEffect, useRef, useState } from "react";
import { usePeticion } from "../../../shared/servicios/usePeticion.js";
import { useAuth } from "../sesion/AuthContext.js";
import { getUsuarios, ROLES_USUARIO, setUsuarioActivo, setUsuarioRol } from "../servicios/administracion.js";

export function useAdministracionUsuarios() {
  const { user } = useAuth();
  const [consulta, setConsulta] = useState({ q: "", page: 0 });
  const listado = usePeticion((signal) => getUsuarios({ ...consulta, signal }), [consulta]);
  const [ocupado, setOcupado] = useState(false);
  const [mensaje, setMensaje] = useState(null);
  const operacion = useRef(null);
  useEffect(() => () => operacion.current?.abort(), []);

  async function guardar(cuenta, campo, valor) {
    if (operacion.current || listado.cargando || cuenta.id === user.id) return;
    const controller = new AbortController();
    operacion.current = controller;
    setOcupado(true); setMensaje(null);
    try {
      const actualizar = campo === "activo" ? setUsuarioActivo : setUsuarioRol;
      await actualizar(cuenta.id, valor, { signal: controller.signal });
      if (controller.signal.aborted) return;
      setMensaje({ tipo: "exito", texto: campo === "activo"
        ? `Cuenta de «${cuenta.nombre}» ${valor ? "activada" : "desactivada"}.`
        : `Rol de «${cuenta.nombre}» actualizado a ${ROLES_USUARIO[valor]}.` });
      listado.recargar();
    } catch (error) {
      if (!controller.signal.aborted && error.status !== 401)
        setMensaje({ tipo: "error", texto: error.message || "No se ha podido guardar la cuenta." });
    } finally {
      operacion.current = null;
      if (!controller.signal.aborted) setOcupado(false);
    }
  }

  return {
    ...listado, consulta, ocupado, mensaje, guardar,
    buscar: (q) => { setMensaje(null); setConsulta({ q: q.trim(), page: 0 }); },
    irPagina: (page) => { setMensaje(null); setConsulta((actual) => ({ ...actual, page })); },
  };
}
