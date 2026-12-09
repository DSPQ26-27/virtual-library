import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { createHash, randomUUID } from 'node:crypto';
import { mkdtempSync, readFileSync, rmSync, rmdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { sql } from './datos-supervision.mjs';

const raiz = fileURLToPath(new URL('../../../', import.meta.url));
const ARCHIVOS = ['libros_import.csv', 'materias_import.csv', 'libro_materias_import.csv'];

/** Importa el ZIP versionado completo, exclusivamente en el contenedor E2E verificado. */
export function cargarCatalogoEstadisticas() {
  sql('catalogo', 'SELECT 1;'); // Verifica id, etiqueta, base y rol antes de copiar archivos.
  const zip = path.join(raiz, 'catalogo/catalogo_100k.zip');
  const temporal = mkdtempSync(path.join(tmpdir(), 'biblioteca-us16-'));
  const permisoTemporal = (conceder) => execFileSync('docker', ['exec', process.env.E2E_CONTAINER_ID,
    'psql', '-X', '-v', 'ON_ERROR_STOP=1', '-U', 'e2e_admin', '-d', 'biblioteca', '-c',
    `${conceder ? 'GRANT' : 'REVOKE'} TEMPORARY ON DATABASE biblioteca ${conceder ? 'TO' : 'FROM'} catalogo_user;`],
  { timeout: 30_000 });
  try {
    permisoTemporal(true);
    const jar = process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, 'bin', process.platform === 'win32' ? 'jar.exe' : 'jar')
      : process.platform === 'win32' ? 'jar.exe' : 'jar';
    execFileSync(jar, ['--extract', '--file', zip, ...ARCHIVOS], { cwd: temporal, timeout: 30_000 });
    for (const archivo of ARCHIVOS) execFileSync('docker', ['cp', path.join(temporal, archivo),
      `${process.env.E2E_CONTAINER_ID}:/tmp/${archivo}`], { timeout: 30_000 });
    // Reutiliza la validación/importación existente. \copy lee el archivo desde psql,
    // sin conceder al rol de Catálogo permisos de lectura de archivos del servidor.
    let importacion = readFileSync(path.join(raiz, 'scripts/importar_catalogo_100k.sql'), 'utf8');
    let copias = 0;
    importacion = importacion.replace(/^COPY (carga_\w+) FROM ('\/tmp\/[\w.]+') WITH \(([^\r\n]+)\);/gm,
      (_, tabla, archivo, opciones) => { copias++; return `\\copy ${tabla} FROM ${archivo} WITH (${opciones})`; });
    assert.equal(copias, 3);
    // Las tablas recién copiadas necesitan estadísticas para validar las relaciones por lotes.
    importacion = importacion.replace('DO $$', () => 'CREATE INDEX ON carga_libros (openlibrary_key);\n'
      + 'ANALYZE carga_libros; ANALYZE carga_materias; ANALYZE carga_relaciones;\nDO $$');
    sql('catalogo', importacion, { timeout: 120_000 });
    const volumen = JSON.parse(sql('catalogo', `SELECT json_build_object('libros', (SELECT count(*) FROM libros),
      'materias', (SELECT count(*) FROM materias), 'relaciones', (SELECT count(*) FROM libro_materias));`));
    assert.ok(volumen.libros >= 100_000);
    return { ...volumen, librosCsv: 100_000, zipSha256: createHash('sha256').update(readFileSync(zip)).digest('hex') };
  } finally {
    try { permisoTemporal(false); }
    finally {
      for (const archivo of ARCHIVOS) rmSync(path.join(temporal, archivo), { force: true });
      rmdirSync(temporal);
    }
  }
}

/** Cien mil registros conocidos: 2 dentro de plazo, 1 vencido, 1 cancelado y 99.996 devueltos. */
export function crearPrestamosEstadisticas(usuarioId) {
  assert.ok(Number.isSafeInteger(usuarioId) && usuarioId > 0);
  const anteriores = JSON.parse(sql('prestamos', `SELECT json_build_object(
    'activos', count(*) FILTER (WHERE estado = 'ACTIVO' AND fecha_vencimiento > LOCALTIMESTAMP),
    'vencidos', count(*) FILTER (WHERE estado = 'ACTIVO' AND fecha_vencimiento <= LOCALTIMESTAMP)) FROM prestamos;`));
  const libros = JSON.parse(sql('catalogo', `SELECT json_agg(l ORDER BY id) FROM
    (SELECT id, titulo FROM libros WHERE origen = 'OPEN_LIBRARY' ORDER BY id LIMIT 1010) l;`));
  assert.equal(libros.length, 1010);
  const marca = `US16-${randomUUID().slice(0, 8)}-`;
  const copias = JSON.parse(sql('catalogo', `WITH nuevas AS (
    INSERT INTO ejemplares (libro_id, codigo, estado)
    SELECT id, '${marca}' || n, CASE WHEN n <= 2 THEN 'PRESTADO' ELSE 'DISPONIBLE' END
    FROM unnest(ARRAY[${libros.map(l => l.id).join(',')}]::bigint[]) WITH ORDINALITY AS l(id, n)
    UNION ALL SELECT ${libros[0].id}, '${marca}vencido', 'PRESTADO'
    RETURNING id, libro_id, codigo, estado)
    SELECT json_agg(json_build_object('id', id, 'libroId', libro_id, 'codigo', codigo, 'estado', estado) ORDER BY id) FROM nuevas;`));
  const primeras = new Map(copias.filter(c => !c.codigo.endsWith('vencido')).map(c => [c.libroId, c]));
  const vencida = copias.find(c => c.codigo.endsWith('vencido'));
  const cantidades = [14000, 13000, 12000, 11000, 10000, 9000, 8000, 7000, 5000, 5000];
  sql('prestamos', `BEGIN;
    INSERT INTO ejemplares_circulacion (ejemplar_id, libro_id, codigo, estado) VALUES
      ${copias.map(c => `(${c.id}, ${c.libroId}, '${c.codigo}', '${c.estado}')`).join(',')};
    WITH distribucion(libro, copia, cantidad, posicion) AS (VALUES
      ${libros.map((l, i) => `(${l.id}, ${primeras.get(l.id).id}, ${cantidades[i] ?? 6}, ${i + 1})`).join(',')}),
    filas AS (SELECT d.*, n, CASE WHEN posicion = 1 AND n IN (1, 2) OR posicion = 2 AND n = 1 THEN 'ACTIVO'
      WHEN posicion = 1 AND n = 3 THEN 'CANCELADO' ELSE 'DEVUELTO' END AS estado
      FROM distribucion d CROSS JOIN LATERAL generate_series(1, cantidad) n)
    INSERT INTO prestamos (ejemplar_id, usuario_id, fecha_prestamo, fecha_vencimiento, fecha_devolucion, estado, numero_renovaciones)
    SELECT CASE WHEN posicion = 1 AND n = 2 THEN ${vencida.id} ELSE copia END, ${usuarioId},
      LOCALTIMESTAMP - INTERVAL '120 days',
      CASE WHEN estado = 'ACTIVO' THEN CASE WHEN posicion = 1 AND n = 2 THEN LOCALTIMESTAMP - INTERVAL '1 day'
        ELSE LOCALTIMESTAMP + INTERVAL '10 days' END ELSE LOCALTIMESTAMP - INTERVAL '90 days' END,
      CASE WHEN estado = 'DEVUELTO' THEN LOCALTIMESTAMP - INTERVAL '60 days' ELSE NULL END, estado, 2
    FROM filas;
    ANALYZE prestamos; ANALYZE ejemplares_circulacion; COMMIT;`, { timeout: 120_000 });
  const insertados = JSON.parse(sql('prestamos', `SELECT json_build_object('total', count(*),
    'activos', count(*) FILTER (WHERE estado = 'ACTIVO'), 'devueltos', count(*) FILTER (WHERE estado = 'DEVUELTO'),
    'cancelados', count(*) FILTER (WHERE estado = 'CANCELADO')) FROM prestamos WHERE usuario_id = ${usuarioId};`));
  assert.deepEqual(insertados, { total: 100_000, activos: 3, devueltos: 99_996, cancelados: 1 });
  return {
    resumen: { activos: anteriores.activos + 2, vencidos: anteriores.vencidos + 1 },
    ranking: libros.slice(0, 10).map((l, i) => ({ libroId: l.id, titulo: l.titulo, totalPrestamos: cantidades[i] - (i === 0 ? 1 : 0) })),
    libroPrestable: libros[2].id,
    limpiar() {
      const ids = copias.map(c => c.id).join(',');
      sql('prestamos', `BEGIN; DELETE FROM prestamos WHERE ejemplar_id IN (${ids});
        DELETE FROM outbox_ejemplares WHERE ejemplar_id IN (${ids});
        DELETE FROM ejemplares_circulacion WHERE ejemplar_id IN (${ids}); COMMIT;`);
      sql('catalogo', `DELETE FROM ejemplares WHERE id IN (${ids});`);
    },
  };
}

/** Percentiles por rango más próximo; no altera las muestras originales. */
export function resumirTiempos(muestras) {
  assert.ok(Array.isArray(muestras) && muestras.length > 0 && muestras.every(n => Number.isFinite(n) && n >= 0));
  const ordenadas = [...muestras].sort((a, b) => a - b);
  return { muestras: muestras.length, mediaMs: muestras.reduce((a, b) => a + b, 0) / muestras.length,
    p50Ms: ordenadas[Math.ceil(muestras.length * .50) - 1], p95Ms: ordenadas[Math.ceil(muestras.length * .95) - 1],
    maxMs: ordenadas.at(-1) };
}
