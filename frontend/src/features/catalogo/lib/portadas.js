// Portadas generadas (diseño B2): la mayoría de los libros importados no tienen foto,
// así que cada portada se dibuja con CSS a partir del título, el autor y la categoría.
// El color y el dibujo identifican la categoría; la posición del dibujo cambia con el
// título para que dos libros de la misma categoría no tengan la misma portada.

const DIBUJOS = {
  ondas: (c) => `repeating-radial-gradient(circle at 100% 100%, transparent 0 10px, rgba(0,0,0,.22) 10px 20px), ${c}`,
  cuadricula: (c) => `linear-gradient(rgba(255,255,255,.22) 1px, transparent 1px) 0 0 / 14px 14px, linear-gradient(90deg, rgba(255,255,255,.22) 1px, transparent 1px) 0 0 / 14px 14px, ${c}`,
  rayas: (c) => `repeating-linear-gradient(0deg, transparent 0 8px, rgba(0,0,0,.22) 8px 12px), ${c}`,
  puntos: (c) => `radial-gradient(rgba(255,255,255,.32) 2px, transparent 2.5px) 0 0 / 12px 12px, ${c}`,
  diagonal: (c) => `repeating-linear-gradient(45deg, transparent 0 8px, rgba(255,255,255,.18) 8px 11px), ${c}`,
  sol: (c) => `radial-gradient(circle at 50% 125%, rgba(255,255,255,.3) 0 48%, transparent 49%), ${c}`,
  columnas: (c) => `repeating-linear-gradient(90deg, transparent 0 10px, rgba(0,0,0,.2) 10px 14px), ${c}`,
  zigzag: (c) => `linear-gradient(135deg, rgba(255,255,255,.2) 25%, transparent 25%) -8px 0 / 16px 16px, linear-gradient(225deg, rgba(255,255,255,.2) 25%, transparent 25%) -8px 0 / 16px 16px, ${c}`,
  cruces: (c) => `linear-gradient(90deg, transparent 44%, rgba(255,255,255,.22) 44% 56%, transparent 56%) 0 0 / 18px 18px, linear-gradient(transparent 44%, rgba(255,255,255,.22) 44% 56%, transparent 56%) 0 0 / 18px 18px, ${c}`,
  anillos: (c) => `repeating-radial-gradient(circle at 50% 50%, transparent 0 8px, rgba(255,255,255,.18) 8px 11px), ${c}`,
  trama: (c) => `repeating-linear-gradient(45deg, transparent 0 7px, rgba(0,0,0,.2) 7px 9px), repeating-linear-gradient(-45deg, transparent 0 7px, rgba(0,0,0,.2) 7px 9px), ${c}`,
  lunares: (c) => `radial-gradient(rgba(255,255,255,.35) 5px, transparent 5.5px) 0 0 / 22px 22px, ${c}`,
  lineas: (c) => `repeating-linear-gradient(-45deg, transparent 0 6px, rgba(255,255,255,.1) 6px 7px), ${c}`,
};

/** Las 15 categorías del catálogo importado (claves sin tildes ni mayúsculas). */
const CATEGORIAS = {
  literatura: { color: "#c8553d", dibujo: "ondas" },
  historia: { color: "#a87a12", dibujo: "rayas" },
  economia: { color: "#2f7d6d", dibujo: "columnas" },
  politica: { color: "#8f3b4b", dibujo: "zigzag" },
  educacion: { color: "#3d6fb0", dibujo: "puntos" },
  arte: { color: "#a3456a", dibujo: "sol" },
  derecho: { color: "#5b5f97", dibujo: "columnas" },
  medicina: { color: "#2f8a8a", dibujo: "cruces" },
  ciencias: { color: "#3f6e5a", dibujo: "diagonal" },
  psicologia: { color: "#7a5aa8", dibujo: "anillos" },
  filosofia: { color: "#6b4e9b", dibujo: "puntos" },
  informatica: { color: "#2f6f9f", dibujo: "cuadricula" },
  ingenieria: { color: "#a0632b", dibujo: "trama" },
  "infantil y juvenil": { color: "#c17d16", dibujo: "lunares" },
};

/** Libros sin categoría (o sin clasificar): gris neutro, para no sugerir una categoría que no tienen. */
const NEUTRA = { color: "#4f535c", dibujo: "lineas" };
const DIBUJOS_NEUTROS = ["lineas", "diagonal", "puntos", "rayas", "anillos"];

/** "Informática " → "informatica" */
export function claveCategoria(categoria) {
  return typeof categoria === "string"
    ? categoria.normalize("NFD").replace(/[̀-ͯ]/g, "").trim().toLowerCase()
    : "";
}

/** Hash pequeño y estable de un texto (el mismo título da siempre la misma portada). */
export function hashTexto(texto) {
  return [...String(texto ?? "")].reduce((suma, letra) => (suma * 31 + letra.codePointAt(0)) % 997, 7);
}

/** true si la categoría tiene color propio (no es "Sin clasificar" ni desconocida). */
export function tieneCategoria(categoria) {
  return Object.hasOwn(CATEGORIAS, claveCategoria(categoria));
}

/**
 * Datos para pintar la portada: color, fondo CSS del dibujo y su desplazamiento.
 * Sin categoría conocida, el color es neutro y el dibujo varía con el título.
 */
export function estiloPortada({ titulo = "", categoria } = {}) {
  const hash = hashTexto(titulo);
  const propia = CATEGORIAS[claveCategoria(categoria)];
  const { color, dibujo } = propia ?? { ...NEUTRA, dibujo: DIBUJOS_NEUTROS[hash % DIBUJOS_NEUTROS.length] };
  return {
    color,
    fondo: DIBUJOS[dibujo](color),
    posicion: `${hash % 40}px ${hash % 23}px`,
    neutra: !propia,
  };
}

/** Tamaño del título según su longitud, en unidades del contenedor (cqi) para escalar con la portada. */
export function tamanoTitulo(titulo = "") {
  const largo = String(titulo).length;
  if (largo > 60) return "9cqi";
  if (largo > 32) return "11cqi";
  if (largo > 16) return "13cqi";
  return "16cqi";
}
