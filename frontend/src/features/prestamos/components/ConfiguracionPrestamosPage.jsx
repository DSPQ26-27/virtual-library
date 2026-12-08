import { useState } from "react";
import { RotateCw } from "lucide-react";
import { usePeticion } from "../../../shared/servicios/usePeticion.js";
import { fechaCorta } from "../../../shared/lib/fechas.js";
import { Aviso } from "../../../shared/ui/aviso.jsx";
import { Button } from "../../../shared/ui/button.jsx";
import { Ayuda, ErrorCampo, Input, Label } from "../../../shared/ui/form.jsx";
import { CabeceraPagina } from "../../../shared/ui/pagina.jsx";
import { CAMPOS, LIMITES, erroresConfiguracion, getConfiguracion, guardarConfiguracion } from "../servicios/configuracionPrestamos.js";

/** "21" → 21; texto vacío o no entero → NaN (lo detecta la validación). */
const numero = (texto) => (/^-?\d+$/.test(texto.trim()) ? Number(texto) : NaN);

function resumen({ diasPrestamo, maxPrestamosActivos, maxRenovaciones }) {
  return `préstamos de ${diasPrestamo} días, máximo ${maxPrestamosActivos} activos a la vez y `
    + `${maxRenovaciones} ${maxRenovaciones === 1 ? "renovación" : "renovaciones"}`;
}

/** Configuración vigente y autor del último cambio. */
function Vigente({ configuracion }) {
  return (
    <section aria-labelledby="vigente-titulo" className="mb-6 rounded-[14px] border border-border bg-card p-4 sm:p-5">
      <h2 id="vigente-titulo" className="m-0 mb-3 text-lg font-bold">Configuración vigente</h2>
      <dl className="m-0 grid gap-3 sm:grid-cols-3">
        {CAMPOS.map((campo) => (
          <div key={campo}>
            <dt className="text-sm text-muted-foreground">{LIMITES[campo].etiqueta}</dt>
            <dd className="m-0 text-2xl font-bold">{configuracion[campo]}</dd>
          </div>
        ))}
      </dl>
      <p className="mt-3 mb-0 text-sm text-muted-foreground">
        {configuracion.actualizadoPorNombre
          ? `Última modificación: ${configuracion.actualizadoPorNombre}, ${fechaCorta(configuracion.actualizadoEn)}.`
          : "Valores iniciales de la instalación."}
      </p>
    </section>
  );
}

/** Formulario con validación, paso de confirmación y errores del servidor por campo. */
function Formulario({ vigente, alGuardar }) {
  const [valores, setValores] = useState(() =>
    Object.fromEntries(CAMPOS.map((campo) => [campo, String(vigente[campo])])));
  const [errores, setErrores] = useState({});
  const [confirmando, setConfirmando] = useState(false);
  const [guardando, setGuardando] = useState(false);
  const datos = Object.fromEntries(CAMPOS.map((campo) => [campo, numero(valores[campo])]));
  const sinCambios = CAMPOS.every((campo) => datos[campo] === vigente[campo]);

  function revisar(event) {
    event.preventDefault();
    const encontrados = erroresConfiguracion(datos);
    setErrores(encontrados);
    setConfirmando(Object.keys(encontrados).length === 0);
  }

  async function confirmar() {
    setGuardando(true);
    try {
      await alGuardar(datos);
    } catch (error) {
      setErrores(error.fieldErrors ?? {});
    } finally {
      setGuardando(false);
      setConfirmando(false);
    }
  }

  return (
    <form noValidate onSubmit={revisar} aria-labelledby="formulario-titulo"
      className="rounded-[14px] border border-border bg-card p-4 sm:p-5">
      <h2 id="formulario-titulo" className="m-0 mb-4 text-lg font-bold">Modificar reglas</h2>
      <fieldset disabled={guardando || confirmando} className="m-0 grid gap-4 border-0 p-0 sm:grid-cols-3">
        <legend className="sr-only">Reglas de préstamo</legend>
        {CAMPOS.map((campo) => {
          const { min, max, etiqueta } = LIMITES[campo];
          return (
            <div key={campo} className="min-w-0">
              <Label htmlFor={campo} className="mb-2">{etiqueta}</Label>
              <Input id={campo} type="number" inputMode="numeric" min={min} max={max} step={1} value={valores[campo]}
                aria-invalid={Boolean(errores[campo])} aria-describedby={`${campo}-ayuda${errores[campo] ? ` ${campo}-error` : ""}`}
                onChange={(event) => setValores((actual) => ({ ...actual, [campo]: event.target.value }))} />
              <Ayuda id={`${campo}-ayuda`}>Entre {min} y {max}.</Ayuda>
              {errores[campo] && <ErrorCampo id={`${campo}-error`}>{errores[campo]}</ErrorCampo>}
            </div>
          );
        })}
      </fieldset>

      {confirmando ? (
        <div role="group" aria-label="Confirmar cambio de reglas" className="mt-4 rounded-xl border border-border p-3">
          <p className="mt-0 text-sm">¿Guardar la nueva configuración: {resumen(datos)}? Se aplicará a los préstamos
            y renovaciones nuevos; los préstamos ya hechos conservan sus fechas.</p>
          <div className="flex flex-wrap gap-2">
            <Button size="sm" disabled={guardando} onClick={confirmar}>Sí, guardar</Button>
            <Button variant="ghost" size="sm" disabled={guardando} onClick={() => setConfirmando(false)}>Cancelar</Button>
          </div>
        </div>
      ) : (
        <Button type="submit" className="mt-4" disabled={sinCambios}>Guardar cambios</Button>
      )}
    </form>
  );
}

/** US18 (#156): panel de administración de las reglas de préstamo. */
export default function ConfiguracionPrestamosPage() {
  const { datos, error, cargando, recargar } = usePeticion((signal) => getConfiguracion({ signal }), []);
  const [guardada, setGuardada] = useState(null);
  const [mensaje, setMensaje] = useState(null);
  const vigente = guardada ?? datos;

  async function guardar(nueva) {
    setMensaje(null);
    try {
      setGuardada(await guardarConfiguracion(nueva));
      setMensaje({ tipo: "exito", texto: "Configuración guardada. Se aplica a los préstamos y renovaciones nuevos." });
    } catch (fallo) {
      setMensaje({ tipo: "error", texto: fallo.message });
      throw fallo;
    }
  }

  function actualizar() {
    setGuardada(null);
    setMensaje(null);
    recargar();
  }

  return (
    <section aria-labelledby="configuracion-titulo">
      <CabeceraPagina id="configuracion-titulo" titulo="Reglas de préstamo" acciones={
        <Button variant="outline" size="sm" disabled={cargando} onClick={actualizar}><RotateCw aria-hidden="true" />Actualizar</Button>
      }><p>Duración, máximo de préstamos activos y renovaciones que se aplican a los préstamos nuevos.</p></CabeceraPagina>

      {mensaje && <Aviso tipo={mensaje.tipo} role={mensaje.tipo === "error" ? "alert" : "status"} className="mb-4"><p>{mensaje.texto}</p></Aviso>}
      {cargando && <p role="status" className="text-muted-foreground">Cargando configuración…</p>}
      {error && <Aviso tipo="error" className="mb-4"><p role="alert">{error}</p>
        <Button variant="outline" size="sm" className="mt-3" onClick={actualizar}>Reintentar</Button></Aviso>}
      {vigente && !cargando && <>
        <Vigente configuracion={vigente} />
        <Formulario key={vigente.actualizadoEn} vigente={vigente} alGuardar={guardar} />
      </>}
    </section>
  );
}
