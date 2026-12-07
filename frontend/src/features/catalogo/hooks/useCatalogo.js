import { useEffect, useState } from "react";
import { getBooks, getCategories } from "../servicios/books.js";
import { usePeticion } from "../../../shared/servicios/usePeticion.js";

const TAMANO_PAGINA = 20;
const FILTROS_INICIALES = { q: "", categoria: "", vista: "TODOS", page: 0 };

/**
 * Lógica de la búsqueda del catálogo, separada de su presentación (#108): filtros, página y
 * resultado de GET /api/libros. Devuelve el estado y las acciones que usa CatalogPage.
 */
export function useBusquedaCatalogo() {
  const [query, setQuery] = useState({ ...FILTROS_INICIALES, revision: 0 });
  const [state, setState] = useState({ query: null, phase: "loading", data: null, message: "" });
  // No mostrar una página anterior bajo filtros nuevos, incluso antes de ejecutar el efecto.
  const loading = state.query !== query || state.phase === "loading";
  const ready = !loading && state.phase === "ready";
  const failed = !loading && state.phase === "error";

  useEffect(() => {
    const controller = new AbortController();
    getBooks({
      q: query.q,
      categoria: query.categoria,
      vista: query.vista,
      page: query.page,
      size: TAMANO_PAGINA,
      sort: "titulo,asc",
      signal: controller.signal,
    }).then(
      (data) => {
        if (controller.signal.aborted) return;
        if (data.totalPages > 0 && data.page >= data.totalPages) {
          // El catálogo puede reducirse mientras se navega o actualiza.
          setQuery((current) => current === query ? { ...current, page: data.totalPages - 1 } : current);
          return;
        }
        setState({ query, phase: "ready", data, message: "" });
      },
      (error) => {
        // Cancelada, o 401: el cliente HTTP ya ha cerrado la sesión.
        if (controller.signal.aborted || error.status === 401) return;
        setState({ query, phase: "error", data: null, message: error.message || "No se ha podido cargar el catálogo." });
      },
    );
    return () => controller.abort();
  }, [query]);

  return {
    query,
    state,
    loading,
    ready,
    failed,
    reload: () => setQuery((current) => ({ ...current, revision: current.revision + 1 })),
    search: (texto) => setQuery((current) => ({ ...current, q: texto.trim(), page: 0, revision: current.revision + 1 })),
    filter: (name, value) => setQuery((current) => ({ ...current, [name]: value, page: 0 })),
    clearFilters: () => setQuery((current) => ({ ...FILTROS_INICIALES, revision: current.revision + 1 })),
    changePage: (page) => setQuery((current) => ({ ...current, page })),
  };
}

/** Categorías para el filtro: { items, phase: "loading" | "ready" | "error", message, reintentar }. */
export function useCategorias() {
  const { datos, error, cargando, recargar } = usePeticion((signal) => getCategories({ signal }), []);
  return {
    items: datos ?? [],
    phase: cargando ? "loading" : error ? "error" : "ready",
    message: error,
    reintentar: recargar,
  };
}
