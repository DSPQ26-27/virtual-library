import { useEffect, useState } from "react";
import { Link, useParams } from "react-router";
import { createBook, getBook, updateBook } from "../servicios/catalogAdmin.js";
import { EMPTY_BOOK, toFormValues, toRequest, validateBook } from "../lib/bookValidation.js";
import { getCategories } from "../servicios/books.js";
import { cn } from "../../../shared/lib/utils.js";
import PortadaGenerada from "./PortadaGenerada.jsx";
import { CabeceraPagina } from "../../../shared/ui/pagina.jsx";
import { Button } from "../../../shared/ui/button.jsx";
import { Ayuda, ErrorCampo, Input, Label, Textarea } from "../../../shared/ui/form.jsx";
import { Aviso } from "../../../shared/ui/aviso.jsx";

const CAMPOS = [
  { name: "titulo", label: "Título", required: true, maxLength: 255 },
  { name: "autor", label: "Autor", required: true, maxLength: 255 },
  { name: "isbn", label: "ISBN", maxLength: 17, help: "10 o 13 dígitos; se admiten guiones.", corto: true },
  { name: "editorial", label: "Editorial", maxLength: 150, corto: true },
  { name: "categoria", label: "Categoría", maxLength: 100, corto: true, sugerencias: true,
    help: "Elige una existente para que la portada tenga su color." },
  { name: "anioPublicacion", label: "Año de publicación", type: "number", min: 0, max: 2100, corto: true },
  { name: "portadaUrl", label: "URL de la portada", type: "url", maxLength: 1000,
    help: "Dirección http o https de la imagen." },
  { name: "descripcion", label: "Descripción", multiline: true, maxLength: 5000 },
];

/**
 * Crear (/admin/libros/nuevo) o editar (/admin/libros/:id/editar) un libro (#52).
 * La key crea un formulario nuevo y limpio para cada libro, sin resetear el estado a mano.
 */
export default function BookForm() {
  const { id } = useParams();
  return <BookFormContent key={id ?? "nuevo"} id={id} />;
}

function BookFormContent({ id }) {
  const editing = id !== undefined;

  const [values, setValues] = useState(EMPTY_BOOK);
  const [fieldErrors, setFieldErrors] = useState({});
  const [phase, setPhase] = useState(editing ? "loading" : "ready");
  const [message, setMessage] = useState({ type: "", text: "" });
  const [retirado, setRetirado] = useState(false);
  const [categorias, setCategorias] = useState([]);

  // Sugerencias para el campo Categoría (las mismas que filtran el catálogo). Si fallan, el campo sigue siendo libre.
  useEffect(() => {
    const controller = new AbortController();
    getCategories({ signal: controller.signal }).then(setCategorias).catch(() => {});
    return () => controller.abort();
  }, []);

  // Al editar, cargar los datos del libro desde la API (al crear no hay nada que cargar).
  useEffect(() => {
    if (!editing) return undefined;

    let active = true;

    getBook(id)
      .then((book) => {
        if (!active) return;
        setValues(toFormValues(book));
        setRetirado(book.retirado);
        setPhase("ready");
      })
      .catch((error) => {
        if (!active) return;
        if (error.status === 401) return; // el cliente HTTP ya ha cerrado la sesión
        setMessage({ type: "error", text: error.message || "No se ha podido cargar el libro." });
        setPhase("loadError");
      });

    return () => {
      active = false;
    };
  }, [id, editing]);

  function change(name, value) {
    setValues((current) => ({ ...current, [name]: value }));
    setFieldErrors((current) => ({ ...current, [name]: undefined }));
    setMessage({ type: "", text: "" });
  }

  async function handleSubmit(event) {
    event.preventDefault();
    if (phase === "saving") return;

    // 1. Validar en el navegador (el backend vuelve a validar)
    const errors = validateBook(values);
    if (Object.keys(errors).length > 0) {
      setFieldErrors(errors);
      setMessage({ type: "error", text: "Revisa los datos del libro." });
      return;
    }

    setPhase("saving");
    setMessage({ type: "", text: "" });

    try {
      // 2. PUT al editar, POST al crear
      const saved = editing
        ? await updateBook(id, toRequest(values))
        : await createBook(toRequest(values));

      setFieldErrors({});
      if (editing) {
        setValues(toFormValues(saved));
        setMessage({ type: "exito", text: "Cambios guardados correctamente." });
      } else {
        setValues(EMPTY_BOOK);
        setMessage({ type: "exito", text: `Libro «${saved.titulo}» creado correctamente.` });
      }
    } catch (error) {
      if (error.status === 401) return; // el cliente HTTP ya ha cerrado la sesión
      // 3. Errores del backend junto a cada campo (400, 409)
      setFieldErrors(error.fieldErrors ?? {});
      setMessage({ type: "error", text: error.message || "No se ha podido guardar el libro." });
    } finally {
      setPhase((current) => (current === "saving" ? "ready" : current));
    }
  }

  return (
    <section className="libro-form" aria-labelledby="libro-form-titulo">
      <CabeceraPagina id="libro-form-titulo" titulo={editing ? "Editar libro" : "Añadir libro"}>
        <p>
          {editing
            ? "Modifica los datos bibliográficos y guarda los cambios."
            : "Introduce los datos del nuevo libro. Título y autor son obligatorios."}
        </p>
      </CabeceraPagina>

      {phase === "loading" && <p role="status" className="text-muted-foreground">Cargando libro…</p>}

      {phase === "loadError" && (
        <div role="alert" className="grid max-w-xl gap-4">
          <Aviso tipo="error"><p>{message.text}</p></Aviso>
          <p className="m-0"><Link to="/catalogo" className="font-semibold text-primary-text hover:text-primary">Volver al catálogo</Link></p>
        </div>
      )}

      {(phase === "ready" || phase === "saving") && (
        <div className="grid items-start gap-10 lg:grid-cols-[minmax(0,1fr)_280px]">
          <form onSubmit={handleSubmit} noValidate className="min-w-0">
            {editing && retirado && (
              <Aviso tipo="error" className="mb-5"><p>Este libro está retirado y no aparece en el catálogo.</p></Aviso>
            )}

            <fieldset className="m-0 grid min-w-0 gap-5 border-0 p-0 sm:grid-cols-2" disabled={phase === "saving"}>
              <legend className="sr-only">Datos bibliográficos</legend>

              {CAMPOS.map((campo) => {
                const fieldId = `libro-${campo.name}`;
                const error = fieldErrors[campo.name];
                const describedBy = [
                  campo.help ? `${fieldId}-ayuda` : null,
                  error ? `${fieldId}-error` : null,
                ].filter(Boolean).join(" ") || undefined;
                const common = {
                  id: fieldId,
                  name: campo.name,
                  value: values[campo.name],
                  maxLength: campo.maxLength,
                  required: campo.required,
                  "aria-invalid": error ? true : undefined,
                  "aria-describedby": describedBy,
                  onChange: (event) => change(campo.name, event.target.value),
                };

                return (
                  <div className={cn("min-w-0", !campo.corto && "sm:col-span-2")} key={campo.name}>
                    <Label htmlFor={fieldId} className="mb-1.5">
                      {campo.label}{campo.required && <span aria-hidden="true" className="text-primary"> *</span>}
                    </Label>
                    {campo.multiline
                      ? <Textarea {...common} rows={5} />
                      : <Input {...common} type={campo.type ?? "text"} min={campo.min} max={campo.max}
                        list={campo.sugerencias ? "libro-categorias" : undefined} />}
                    {campo.help && <Ayuda id={`${fieldId}-ayuda`}>{campo.help}</Ayuda>}
                    {error && <ErrorCampo className="libro-form__error-campo" id={`${fieldId}-error`}>{error}</ErrorCampo>}
                  </div>
                );
              })}
              <datalist id="libro-categorias">
                {categorias.map((categoria) => <option key={categoria} value={categoria} />)}
              </datalist>

              <div className="flex flex-wrap items-center gap-4 sm:col-span-2">
                <Button type="submit" size="lg">
                  {phase === "saving" ? "Guardando…" : editing ? "Guardar cambios" : "Crear libro"}
                </Button>
                <Link to="/catalogo" className="libro-form__volver font-semibold text-muted-foreground hover:text-foreground">Volver al catálogo</Link>
              </div>
            </fieldset>

            <div aria-live="polite" aria-atomic="true" className="mt-5 empty:hidden">
              {message.type === "exito" && <Aviso tipo="exito"><p>{message.text}</p></Aviso>}
            </div>

            <div role="alert" aria-atomic="true" className="mt-5 empty:hidden">
              {message.type === "error" && <Aviso tipo="error"><p>{message.text}</p></Aviso>}
            </div>
          </form>

          <aside aria-label="Vista previa de la portada" className="order-first rounded-[14px] border border-border bg-card p-5 lg:sticky lg:top-24 lg:order-none">
            <p className="mt-0 mb-3 text-sm font-bold">Así se verá en el catálogo</p>
            <PortadaGenerada
              titulo={values.titulo.trim() || "Título del libro"}
              autor={values.autor.trim() || "Autor"}
              categoria={values.categoria}
              portadaUrl={values.portadaUrl.trim()}
              className="mx-auto w-40 lg:w-full"
            />
            <p className="mt-3 mb-0 text-[13px] text-subtle-foreground">
              Sin URL de portada, se genera con el título, el autor y el color de la categoría.
            </p>
          </aside>
        </div>
      )}
    </section>
  );
}
