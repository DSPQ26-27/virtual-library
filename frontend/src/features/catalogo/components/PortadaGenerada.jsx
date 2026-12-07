import { useState } from "react";
import { estiloPortada, tamanoTitulo } from "../lib/portadas.js";
import { cn } from "../../../shared/lib/utils.js";

/**
 * Portada de un libro generada con CSS (diseño B2): franja con el color y el dibujo de la
 * categoría y, debajo, el título en serif y el autor sobre papel. Si el libro trae portadaUrl,
 * la foto se pone encima; si no carga, se queda la generada.
 *
 * Es decorativa (aria-hidden): el título y el autor siempre aparecen también como texto.
 * El tamaño lo decide quien la usa con className (ancho); la letra escala con el ancho.
 */
export default function PortadaGenerada({ titulo, autor, categoria, portadaUrl, variante = "normal", className }) {
  const [fotoRota, setFotoRota] = useState(false);
  const { fondo, posicion } = estiloPortada({ titulo, categoria });
  const miniatura = variante === "miniatura";
  const foto = typeof portadaUrl === "string" && /^https?:\/\//i.test(portadaUrl) && !fotoRota ? portadaUrl : null;

  return (
    <span
      aria-hidden="true"
      className={cn(
        "@container relative flex aspect-[2/3] flex-col overflow-hidden bg-paper text-ink select-none",
        miniatura ? "rounded-[4px]" : "rounded-md shadow-[0_10px_24px_rgba(0,0,0,.4)]",
        className
      )}
    >
      <span className="block flex-[0_0_44%]" style={{ background: fondo, backgroundPosition: posicion }} />
      {!miniatura && (
        <span className="flex min-h-0 flex-1 flex-col justify-between gap-1 p-[8cqi]">
          <span
            className="line-clamp-4 font-serif leading-[1.05] break-words hyphens-auto"
            style={{ fontSize: tamanoTitulo(titulo) }}
            lang="es"
          >
            {titulo}
          </span>
          {autor && (
            <span className="truncate text-[max(8px,6.5cqi)] font-extrabold tracking-[.02em] uppercase">
              {autor}
            </span>
          )}
        </span>
      )}
      {foto && (
        <img
          src={foto}
          alt=""
          loading="lazy"
          decoding="async"
          referrerPolicy="no-referrer"
          onError={() => setFotoRota(true)}
          // Open Library devuelve una imagen de 1×1 px cuando no tiene la portada.
          onLoad={(event) => { if (event.currentTarget.naturalWidth < 10) setFotoRota(true); }}
          className="absolute inset-0 size-full bg-paper object-cover"
        />
      )}
    </span>
  );
}
