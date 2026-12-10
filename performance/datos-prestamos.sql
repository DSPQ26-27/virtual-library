\if :{?catalogo}
\else
\set catalogo 100000
\endif
BEGIN;
SET LOCAL biblioteca_perf.catalogo = :'catalogo';
-- Valor numerico validado por preparar-prestamos.ps1 antes de ejecutar psql.
SET LOCAL biblioteca_perf.estudiantes = :'estudiantes';

-- Solo continuar sobre el catalogo y los estudiantes preparados en los pasos anteriores.
DO $$ BEGIN
  IF (SELECT count(*) FROM catalogo.libros) <> current_setting('biblioteca_perf.catalogo')::integer
     OR (SELECT count(*) FROM usuarios.usuarios) <> current_setting('biblioteca_perf.estudiantes')::integer+1
     OR (SELECT count(*) FROM usuarios.usuarios WHERE rol='ESTUDIANTE' AND activo
         AND email ~ '^estudiante[0-9]{4}@performance[.]test$') <> current_setting('biblioteca_perf.estudiantes')::integer
     OR EXISTS (SELECT 1 FROM catalogo.ejemplares)
     OR EXISTS (SELECT 1 FROM prestamos.ejemplares_circulacion)
     OR EXISTS (SELECT 1 FROM prestamos.prestamos)
     OR EXISTS (SELECT 1 FROM prestamos.solicitudes_espera) THEN
    RAISE EXCEPTION 'El catalogo y los estudiantes no coinciden con la preparacion esperada o hay circulacion previa';
  END IF;
END $$;

-- Numerar los mismos libros y estudiantes en cada preparacion, sin asumir sus ids.
CREATE TEMP TABLE datos_libros ON COMMIT DROP AS
SELECT id, row_number() OVER (ORDER BY id)::integer AS numero
FROM catalogo.libros ORDER BY id LIMIT GREATEST(1000,current_setting('biblioteca_perf.estudiantes')::integer+200);
CREATE TEMP TABLE datos_usuarios ON COMMIT DROP AS
SELECT id, row_number() OVER (ORDER BY email)::integer AS numero
FROM usuarios.usuarios WHERE rol='ESTUDIANTE' ORDER BY email;

-- Una copia por libro: conservar 200 prestadas y 100 inactivas; ampliar las libres para el estres.
INSERT INTO catalogo.ejemplares (libro_id, codigo, estado, activo)
SELECT id, 'PERF-COPIA-' || numero,
       CASE WHEN numero BETWEEN 701 AND 900 THEN 'PRESTADO' ELSE 'DISPONIBLE' END,
       NOT (numero BETWEEN 901 AND 1000)
FROM datos_libros;
INSERT INTO prestamos.ejemplares_circulacion
    (ejemplar_id, libro_id, codigo, estado, activo, libro_retirado)
SELECT e.id, e.libro_id, e.codigo, e.estado, e.activo, l.retirado
FROM catalogo.ejemplares e JOIN catalogo.libros l ON l.id=e.libro_id;

-- Estudiantes 1..200: un prestamo activo cada uno; los ultimos 50 estan vencidos.
INSERT INTO prestamos.prestamos
    (ejemplar_id, usuario_id, fecha_prestamo, fecha_vencimiento, estado)
SELECT e.id, u.id,
       CASE WHEN l.numero <= 850 THEN CURRENT_DATE - INTERVAL '10 days' ELSE CURRENT_DATE - INTERVAL '40 days' END,
       CASE WHEN l.numero <= 850 THEN CURRENT_DATE + INTERVAL '20 days' ELSE CURRENT_DATE - INTERVAL '10 days' END,
       'ACTIVO'
FROM catalogo.ejemplares e JOIN datos_libros l ON l.id=e.libro_id
JOIN datos_usuarios u ON u.numero=l.numero-700
WHERE l.numero BETWEEN 701 AND 900;

-- Estudiantes 201..300: historial de un prestamo devuelto a tiempo; la copia esta libre.
INSERT INTO prestamos.prestamos
    (ejemplar_id, usuario_id, fecha_prestamo, fecha_vencimiento, fecha_devolucion, estado)
SELECT e.id, u.id, CURRENT_DATE - INTERVAL '60 days', CURRENT_DATE - INTERVAL '30 days',
       CURRENT_DATE - INTERVAL '40 days', 'DEVUELTO'
FROM catalogo.ejemplares e JOIN datos_libros l ON l.id=e.libro_id
JOIN datos_usuarios u ON u.numero=l.numero+200
WHERE l.numero BETWEEN 1 AND 100;

-- Estudiantes 301..350: cinco personas esperando cada uno de los libros 701..710.
INSERT INTO prestamos.solicitudes_espera (libro_id, usuario_id, fecha_solicitud, estado)
SELECT l.id, u.id, CURRENT_TIMESTAMP - INTERVAL '1 day' + u.numero * INTERVAL '1 second', 'PENDIENTE'
FROM datos_usuarios u JOIN datos_libros l ON l.numero=701+(u.numero-301)/5
WHERE u.numero BETWEEN 301 AND 350;

-- No confirmar datos que contradigan la disponibilidad de los dos servicios.
DO $$ BEGIN
  IF EXISTS (
      SELECT 1 FROM catalogo.ejemplares e FULL JOIN prestamos.ejemplares_circulacion c ON c.ejemplar_id=e.id
      WHERE e.libro_id IS DISTINCT FROM c.libro_id OR e.estado IS DISTINCT FROM c.estado
         OR e.activo IS DISTINCT FROM c.activo OR e.codigo IS DISTINCT FROM c.codigo)
     OR EXISTS (
      SELECT 1 FROM prestamos.ejemplares_circulacion c
      WHERE (c.estado='PRESTADO') <> EXISTS (
        SELECT 1 FROM prestamos.prestamos p WHERE p.ejemplar_id=c.ejemplar_id AND p.estado='ACTIVO')) THEN
    RAISE EXCEPTION 'Los estados de las copias y los prestamos no son coherentes';
  END IF;
END $$;
COMMIT;

-- Actualizar las estadisticas de consultas antes de medir.
ANALYZE catalogo.libros;
ANALYZE catalogo.ejemplares;
ANALYZE usuarios.usuarios;
ANALYZE prestamos.ejemplares_circulacion;
ANALYZE prestamos.prestamos;
ANALYZE prestamos.solicitudes_espera;

SELECT json_build_object(
  'ejemplares', (SELECT count(*) FROM catalogo.ejemplares),
  'disponibles', (SELECT count(*) FROM catalogo.ejemplares WHERE activo AND estado='DISPONIBLE'),
  'prestados', (SELECT count(*) FROM catalogo.ejemplares WHERE activo AND estado='PRESTADO'),
  'inactivos', (SELECT count(*) FROM catalogo.ejemplares WHERE NOT activo),
  'activos', (SELECT count(*) FROM prestamos.prestamos WHERE estado='ACTIVO'),
  'vencidos', (SELECT count(*) FROM prestamos.prestamos WHERE estado='ACTIVO' AND fecha_vencimiento<CURRENT_TIMESTAMP),
  'devueltos', (SELECT count(*) FROM prestamos.prestamos WHERE estado='DEVUELTO'),
  'espera', (SELECT count(*) FROM prestamos.solicitudes_espera WHERE estado='PENDIENTE'),
  'libroDisponibleId', (SELECT libro_id FROM catalogo.ejemplares WHERE codigo='PERF-COPIA-1'),
  'libroEsperaId', (SELECT libro_id FROM catalogo.ejemplares WHERE codigo='PERF-COPIA-701')
);
