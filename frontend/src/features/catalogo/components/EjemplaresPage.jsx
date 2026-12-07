import { useEffect, useRef, useState } from "react";
import { Link, useParams } from "react-router";
import { useAuth } from "../../usuarios/sesion/AuthContext.js";
import { canManageCatalog } from "../../usuarios/sesion/roles.js";
import { getBook } from "../servicios/catalogAdmin.js";
import {
  createEjemplar, getEjemplares, retireEjemplar, updateEjemplar, validateEjemplar,
} from "../servicios/ejemplares.js";
import { ChevronLeft, RotateCw } from "lucide-react";
import { cn } from "../../../shared/lib/utils.js";
import { Button } from "../../../shared/ui/button.jsx";
import { ErrorCampo, Input, Label, Select } from "../../../shared/ui/form.jsx";
import { Aviso } from "../../../shared/ui/aviso.jsx";

const EMPTY_EJEMPLAR = { codigo: "", estado: "DISPONIBLE" };

export default function EjemplaresPage() {
  const { id } = useParams();
  return <EjemplaresContent key={id} libroId={id} />;
}

function EjemplaresContent({ libroId }) {
  const { user } = useAuth();
  const staff = canManageCatalog(user);
  const [revision, setRevision] = useState(0);
  const [state, setState] = useState({ revision: null, phase: "loading", book: null, data: null, message: "" });
  const [values, setValues] = useState(EMPTY_EJEMPLAR);
  const [editing, setEditing] = useState(null);
  const [fieldErrors, setFieldErrors] = useState({});
  const [confirming, setConfirming] = useState(null);
  const [busy, setBusy] = useState("");
  const [message, setMessage] = useState({ type: "", text: "" });
  const mounted = useRef(true);
  const working = useRef(false);
  const codigoRef = useRef(null);
  const loading = state.revision !== revision || state.phase === "loading";
  const ready = !loading && state.phase === "ready";

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    let active = true;

    Promise.all([getBook(libroId), getEjemplares(libroId, { signal: controller.signal })])
      .then(([book, data]) => {
        if (active) setState({ revision, phase: "ready", book, data, message: "" });
      })
      .catch((error) => {
        if (!active) return;
        if (error.status === 401) return; // el cliente HTTP ya ha cerrado la sesión
        setState({ revision, phase: "error", book: null, data: null,
          message: error.message || "No se han podido cargar los ejemplares." });
      });

    return () => {
      active = false;
      controller.abort();
    };
  }, [libroId, revision]);

  function resetForm() {
    setEditing(null);
    setValues(EMPTY_EJEMPLAR);
    setFieldErrors({});
  }

  function change(name, value) {
    setValues((current) => ({ ...current, [name]: value }));
    setFieldErrors((current) => ({ ...current, [name]: undefined }));
    setMessage({ type: "", text: "" });
  }

  function edit(ejemplar) {
    setEditing(ejemplar.id);
    setValues({ codigo: ejemplar.codigo, estado: ejemplar.estado });
    setFieldErrors({});
    setConfirming(null);
    setMessage({ type: "", text: "" });
    codigoRef.current?.focus();
  }

  function showError(error, fallback) {
    if (error.status === 401) return; // el cliente HTTP ya ha cerrado la sesión
    setFieldErrors(error.fieldErrors ?? {});
    setMessage({ type: "error", text: error.message || fallback });
  }

  async function save(event) {
    event.preventDefault();
    if (!staff || !ready || working.current) return;
    const errors = validateEjemplar(values);
    if (Object.keys(errors).length) {
      setFieldErrors(errors);
      setMessage({ type: "error", text: "Revisa los datos del ejemplar." });
      return;
    }

    working.current = true;
    setBusy("saving");
    setMessage({ type: "", text: "" });
    setFieldErrors({});
    try {
      const datos = { codigo: values.codigo.trim(), estado: values.estado };
      const saved = editing === null
        ? await createEjemplar(libroId, datos)
        : await updateEjemplar(libroId, editing, datos);
      if (!mounted.current) return;
      setMessage({ type: "success", text: editing === null
        ? `Ejemplar «${saved.codigo}» registrado correctamente.`
        : `Cambios del ejemplar «${saved.codigo}» guardados correctamente.` });
      resetForm();
      setConfirming(null);
      setRevision((current) => current + 1);
    } catch (error) {
      if (mounted.current) showError(error, "No se ha podido guardar el ejemplar.");
    } finally {
      working.current = false;
      if (mounted.current) setBusy("");
    }
  }

  async function retire(ejemplar) {
    if (!staff || !ready || working.current) return;
    working.current = true;
    setBusy("retiring");
    setMessage({ type: "", text: "" });
    try {
      await retireEjemplar(libroId, ejemplar.id);
      if (!mounted.current) return;
      if (editing === ejemplar.id) resetForm();
      setConfirming(null);
      setMessage({ type: "success", text: `Ejemplar «${ejemplar.codigo}» retirado correctamente.` });
      setRevision((current) => current + 1);
    } catch (error) {
      if (mounted.current) showError(error, "No se ha podido retirar el ejemplar.");
    } finally {
      working.current = false;
      if (mounted.current) setBusy("");
    }
  }

  return (
    <section className="catalogo ejemplares" aria-labelledby="ejemplares-titulo">
      <Link to={`/libros/${libroId}`} className="mb-4 inline-flex items-center gap-1 text-sm font-semibold text-muted-foreground no-underline hover:text-foreground">
        <ChevronLeft aria-hidden="true" className="size-4" />Ficha del libro
      </Link>
      <header className="catalogo__cabecera mb-2 flex flex-wrap items-end justify-between gap-4">
        <div className="min-w-0">
          <p className="m-0 text-sm font-bold text-primary-text">Gestión de ejemplares</p>
          <h1 id="ejemplares-titulo" className="m-0 font-serif text-[clamp(2rem,4.5vw,3rem)] leading-[1.05] font-normal break-words">
            Ejemplares{ready ? ` de «${state.book.titulo}»` : ""}
          </h1>
        </div>
        <Button variant="outline" size="sm" disabled={loading || Boolean(busy)}
          onClick={() => {
            setConfirming(null);
            setRevision((current) => current + 1);
          }}>
          <RotateCw aria-hidden="true" />{!loading && state.phase === "error" ? "Reintentar" : "Actualizar"}
        </Button>
      </header>

      <div role="status" aria-atomic="true" className="mb-3 grid gap-3 empty:hidden">
        {loading && <p className="m-0 text-muted-foreground">Cargando ejemplares…</p>}
        {message.type === "success" && <Aviso tipo="exito"><p className="catalogo__exito">{message.text}</p></Aviso>}
      </div>
      <div role="alert" aria-atomic="true" className="mb-3 grid gap-3 empty:hidden">
        {!loading && state.phase === "error" && <Aviso tipo="error"><p className="catalogo__error">{state.message}</p></Aviso>}
        {message.type === "error" && <Aviso tipo="error"><p className="catalogo__error">{message.text}</p></Aviso>}
      </div>

      <div aria-busy={loading || Boolean(busy)}>
        {ready && (
          <>
            <p className="catalogo__resumen m-0 text-base font-semibold" role="status">
              Total de ejemplares: {state.data.total} · Disponibles: {state.data.disponibles}
            </p>
            <p className="catalogo__ayuda mt-0.5 mb-5 text-[13px] text-subtle-foreground">El total incluye los ejemplares retirados.</p>
            {state.book.retirado && <Aviso tipo="error" className="mb-5"><p className="catalogo__error">Este libro está retirado del catálogo.</p></Aviso>}

            <div className={cn("grid items-start gap-8", staff && "lg:grid-cols-[minmax(0,1fr)_360px]")}>
              {state.data.ejemplares.length === 0 ? (
                <p className="catalogo__vacio m-0 rounded-[14px] border border-dashed border-border px-5 py-10 text-center text-muted-foreground" role="status">Este libro todavía no tiene ejemplares.</p>
              ) : (
                <ul className="ejemplares__lista m-0 grid list-none gap-3 p-0 sm:grid-cols-2" aria-label="Ejemplares del libro">
                  {state.data.ejemplares.map((ejemplar) => (
                    <li key={ejemplar.id} className={cn("catalogo__libro flex min-w-0 flex-col gap-2 rounded-[14px] bg-card p-4",
                      !ejemplar.activo && "bg-transparent ring-1 ring-border", editing === ejemplar.id && "ring-2 ring-primary")}>
                      <div className="flex items-start justify-between gap-2">
                        <h2 className={cn("m-0 text-base font-extrabold break-all", !ejemplar.activo && "text-subtle-foreground")}>Ejemplar {ejemplar.codigo}</h2>
                        {!ejemplar.activo && <p className="ejemplares__retirado m-0 shrink-0 rounded-full px-2.5 py-0.5 text-xs font-bold text-subtle-foreground ring-1 ring-border">Retirado</p>}
                      </div>
                      <div className="grid gap-0.5 text-[13px] text-muted-foreground [&_strong]:font-semibold [&_strong]:text-subtle-foreground">
                        <p className="m-0"><strong>Identificador:</strong> {ejemplar.id}</p>
                        <p className={cn("m-0 font-bold", !ejemplar.activo ? "text-subtle-foreground" : ejemplar.estado === "DISPONIBLE" ? "text-primary-text" : "text-foreground")}>
                          <strong>Estado:</strong> {ejemplar.estado === "DISPONIBLE" ? "Disponible" : "Prestado"}
                        </p>
                      </div>

                      {staff && ejemplar.activo && (
                        <div className="catalogo__gestion mt-1">
                          {confirming === ejemplar.id ? (
                            <div className="grid gap-2 rounded-xl border border-destructive/50 bg-destructive-surface p-3">
                              <p className="catalogo__confirmacion m-0 text-[13px] text-destructive-text" role="alert">
                                ¿Retirar el ejemplar «{ejemplar.codigo}»? Se conservará su registro.
                              </p>
                              <div className="flex flex-wrap gap-2">
                                <Button size="sm" variant="destructive" className="catalogo__retirar"
                                  disabled={Boolean(busy)} onClick={() => retire(ejemplar)}>
                                  {busy === "retiring" ? "Retirando…" : "Sí, retirar"}
                                </Button>
                                <Button size="sm" variant="ghost" disabled={Boolean(busy)}
                                  onClick={() => setConfirming(null)}>Cancelar</Button>
                              </div>
                            </div>
                          ) : (
                            <div className="flex flex-wrap gap-2">
                              <Button size="sm" variant="secondary" disabled={Boolean(busy)}
                                aria-label={`Editar ejemplar ${ejemplar.codigo}`} onClick={() => edit(ejemplar)}>Editar</Button>
                              <Button size="sm" variant="destructive" className="catalogo__retirar" disabled={Boolean(busy)}
                                aria-label={`Retirar ejemplar ${ejemplar.codigo}`} onClick={() => {
                                  setConfirming(ejemplar.id);
                                  setMessage({ type: "", text: "" });
                                }}>Retirar</Button>
                            </div>
                          )}
                        </div>
                      )}
                    </li>
                  ))}
                </ul>
              )}

              {staff && (
                <form className="ejemplares__formulario rounded-[14px] border border-border bg-card p-5 lg:sticky lg:top-24" onSubmit={save} noValidate
                  aria-labelledby="ejemplar-form-titulo">
                  <h2 id="ejemplar-form-titulo" className="mt-0 mb-4 font-serif text-2xl font-normal">
                    {editing === null ? "Registrar ejemplar" : `Editar ejemplar ${editing}`}
                  </h2>
                  <fieldset className="m-0 grid min-w-0 gap-4 border-0 p-0" disabled={Boolean(busy)}>
                    <legend className="sr-only">Datos del ejemplar</legend>
                    <div>
                      <Label htmlFor="ejemplar-codigo" className="mb-1.5">Código del ejemplar</Label>
                      <Input ref={codigoRef} id="ejemplar-codigo" name="codigo" value={values.codigo} required maxLength={50}
                        aria-invalid={fieldErrors.codigo ? true : undefined}
                        aria-describedby={fieldErrors.codigo ? "ejemplar-codigo-error" : undefined}
                        onChange={(event) => change("codigo", event.target.value)} />
                      {fieldErrors.codigo && <ErrorCampo className="catalogo__error" id="ejemplar-codigo-error">{fieldErrors.codigo}</ErrorCampo>}
                    </div>
                    <div>
                      <Label htmlFor="ejemplar-estado" className="mb-1.5">Estado</Label>
                      <Select id="ejemplar-estado" name="estado" value={values.estado} required
                        aria-invalid={fieldErrors.estado ? true : undefined}
                        aria-describedby={fieldErrors.estado ? "ejemplar-estado-error" : undefined}
                        onChange={(event) => change("estado", event.target.value)}>
                        <option value="DISPONIBLE">Disponible</option>
                        <option value="PRESTADO">Prestado</option>
                      </Select>
                      {fieldErrors.estado && <ErrorCampo className="catalogo__error" id="ejemplar-estado-error">{fieldErrors.estado}</ErrorCampo>}
                    </div>
                    <div className="ejemplares__acciones flex flex-wrap gap-2">
                      <Button type="submit" className="flex-1">
                        {busy === "saving" ? "Guardando…" : editing === null ? "Registrar ejemplar" : "Guardar cambios"}
                      </Button>
                      {editing !== null && <Button variant="ghost" onClick={resetForm}>Cancelar edición</Button>}
                    </div>
                  </fieldset>
                </form>
              )}
            </div>
          </>
        )}
      </div>
      <p className="ejemplares__volver mt-10 mb-0"><Link to="/catalogo" className="font-semibold text-primary-text hover:text-primary">Volver al catálogo</Link></p>
    </section>
  );
}
