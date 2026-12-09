import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';

export const CLAVE_SUPERVISION = 'ClaveE2E123!';
const ROLES = { usuarios: 'usuarios_user', catalogo: 'catalogo_user', prestamos: 'prestamos_user' };
const literal = texto => `'${String(texto).replaceAll("'", "''")}'`;

/** Solo modifica el contenedor temporal creado y etiquetado por run-isolated.mjs. */
export function sql(esquema, consulta, { timeout = 30_000 } = {}) {
  const id = process.env.E2E_CONTAINER_ID;
  const etiquetaEsperada = process.env.E2E_CONTAINER_LABEL;
  assert.match(id || '', /^[a-f0-9]{64}$/);
  assert.match(etiquetaEsperada || '', /^biblioteca-e2e-[a-f0-9-]+$/);
  assert.equal(process.env.E2E_DB_NAME, 'biblioteca');
  assert.ok(Object.hasOwn(ROLES, esquema));
  const etiqueta = execFileSync('docker', ['inspect', '--format', '{{index .Config.Labels "biblioteca.e2e"}}', id], { encoding: 'utf8' }).trim();
  assert.equal(etiqueta, etiquetaEsperada);
  return execFileSync('docker', ['exec', '-i', id, 'psql', '-X', '-q', '-t', '-A', '-v', 'ON_ERROR_STOP=1',
    '-U', ROLES[esquema], '-d', 'biblioteca'], { input: consulta, encoding: 'utf8', timeout }).trim();
}

/** Datos reproducibles del panel: cuentas reales y 24 préstamos de prueba (21 activos, 1 vencido y 2 devueltos). */
export async function crearDatosSupervision(api) {
  const marca = randomUUID().slice(0, 8);
  async function cuenta(nombre, rol = 'STUDENT') {
    const email = `supervision-${randomUUID()}@example.com`;
    const respuesta = await api.post('/api/auth/register', { data: { nombre, email, password: CLAVE_SUPERVISION } });
    assert.equal(respuesta.status(), 201, await respuesta.text());
    const datos = await respuesta.json();
    assert.ok(Number.isSafeInteger(datos.id) && datos.id > 0);
    if (rol !== 'STUDENT') sql('usuarios', `UPDATE usuarios SET rol = ${literal(rol)} WHERE id = ${datos.id};`);
    return { id: datos.id, nombre, email };
  }
  const bibliotecario = await cuenta(`Bibliotecario US13 ${marca}`, 'LIBRARIAN');
  const administrador = await cuenta(`Administrador US13 ${marca}`, 'ADMIN');
  const estudiantes = [];
  for (let i = 0; i < 6; i++) estudiantes.push(await cuenta(`Estudiante US13 ${marca} ${i + 1}`));

  const libros = JSON.parse(sql('catalogo', `WITH nuevos AS (
    INSERT INTO libros (titulo, autor, categoria) VALUES ${Array.from({ length: 24 }, (_, i) =>
      `(${literal(`US13 ${marca} Libro ${String(i + 1).padStart(2, '0')}`)}, 'Autora de supervisión', 'Supervisión E2E')`).join(',')}
    RETURNING id, titulo)
    SELECT json_agg(json_build_object('id', id, 'titulo', titulo) ORDER BY titulo) FROM nuevos;`));
  const copias = JSON.parse(sql('catalogo', `WITH nuevas AS (
    INSERT INTO ejemplares (libro_id, codigo, estado) VALUES ${libros.map((libro, i) =>
      `(${libro.id}, ${literal(`US13-${marca}-${i + 1}`)}, '${i < 22 ? 'PRESTADO' : 'DISPONIBLE'}')`).join(',')}
    RETURNING id, libro_id, codigo)
    SELECT json_agg(json_build_object('id', id, 'libroId', libro_id, 'codigo', codigo) ORDER BY libro_id) FROM nuevas;`));
  const porLibro = new Map(libros.map(libro => [libro.id, libro]));
  const circulacion = copias.map((copia, i) => `(${copia.id}, ${copia.libroId}, TRUE, FALSE,
    '${i < 22 ? 'PRESTADO' : 'DISPONIBLE'}', 0, ${literal(copia.codigo)})`).join(',');
  const prestamos = copias.map((copia, i) => {
    const inicio = i < 21 ? `LOCALTIMESTAMP - INTERVAL '5 days' + INTERVAL '${i} hours'`
      : i === 21 ? "LOCALTIMESTAMP - INTERVAL '40 days'" : "LOCALTIMESTAMP - INTERVAL '60 days'";
    const fin = `(${inicio}) + INTERVAL '30 days'`;
    const devolucion = i < 22 ? 'NULL' : `LOCALTIMESTAMP - INTERVAL '${i === 22 ? 20 : 10} days'`;
    return `(${copia.id}, ${estudiantes[i % estudiantes.length].id}, ${inicio}, ${fin}, ${devolucion}, '${i < 22 ? 'ACTIVO' : 'DEVUELTO'}')`;
  }).join(',');
  const filas = JSON.parse(sql('prestamos', `BEGIN;
    INSERT INTO ejemplares_circulacion (ejemplar_id, libro_id, activo, libro_retirado, estado, version, codigo) VALUES ${circulacion};
    WITH nuevos AS (
      INSERT INTO prestamos (ejemplar_id, usuario_id, fecha_prestamo, fecha_vencimiento, fecha_devolucion, estado) VALUES ${prestamos}
      RETURNING id, ejemplar_id, usuario_id, fecha_prestamo, fecha_vencimiento, fecha_devolucion)
    SELECT json_agg(json_build_object('id', id, 'ejemplarId', ejemplar_id, 'usuarioId', usuario_id,
      'fechaPrestamo', fecha_prestamo, 'fechaVencimiento', fecha_vencimiento, 'fechaDevolucion', fecha_devolucion)
      ORDER BY ejemplar_id) FROM nuevos;
    COMMIT;`));
  const porCopia = new Map(copias.map((copia, i) => [copia.id, { ...copia, estado: i < 21 ? 'ACTIVO' : i === 21 ? 'VENCIDO' : 'DEVUELTO' }]));
  const porEstudiante = new Map(estudiantes.map(estudiante => [estudiante.id, estudiante]));
  const datos = filas.map(fila => {
    const copia = porCopia.get(fila.ejemplarId);
    const estudiante = porEstudiante.get(fila.usuarioId);
    return { ...fila, libroId: copia.libroId, titulo: porLibro.get(copia.libroId).titulo,
      ejemplarCodigo: copia.codigo, estado: copia.estado, estudianteNombre: estudiante.nombre, estudianteEmail: estudiante.email };
  });
  return {
    bibliotecario, administrador, estudiante: estudiantes[0], filas: datos,
    limpiar() {
      const idsCopias = copias.map(copia => copia.id).join(',');
      const idsLibros = libros.map(libro => libro.id).join(',');
      sql('prestamos', `BEGIN;
        DELETE FROM prestamos WHERE ejemplar_id IN (${idsCopias});
        DELETE FROM outbox_ejemplares WHERE ejemplar_id IN (${idsCopias});
        DELETE FROM ejemplares_circulacion WHERE ejemplar_id IN (${idsCopias}); COMMIT;`);
      sql('catalogo', `BEGIN; DELETE FROM ejemplares WHERE id IN (${idsCopias});
        DELETE FROM libros WHERE id IN (${idsLibros}); COMMIT;`);
    },
  };
}
