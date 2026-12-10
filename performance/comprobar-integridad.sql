-- Solo lectura, despues de Gatling: comprobar reglas y replicas sin cambiar datos.
SELECT json_build_object(
  'prestamosDuplicados', (SELECT count(*) FROM (
    SELECT ejemplar_id FROM prestamos.prestamos WHERE estado='ACTIVO' GROUP BY ejemplar_id HAVING count(*)>1) d),
  'limitesSuperados', (SELECT count(*) FROM (
    SELECT usuario_id FROM prestamos.prestamos WHERE estado='ACTIVO' GROUP BY usuario_id
    HAVING count(*)>(SELECT max_prestamos_activos FROM prestamos.configuracion_prestamos WHERE id=1)) d),
  'estadosIncoherentes', (SELECT count(*) FROM prestamos.ejemplares_circulacion c
    WHERE (c.estado='PRESTADO') <> EXISTS (
      SELECT 1 FROM prestamos.prestamos p WHERE p.ejemplar_id=c.ejemplar_id AND p.estado='ACTIVO')),
  'esperasDuplicadas', (SELECT count(*) FROM (
    SELECT libro_id, usuario_id FROM prestamos.solicitudes_espera WHERE estado='PENDIENTE'
    GROUP BY libro_id, usuario_id HAVING count(*)>1) d),
  'referenciasHuerfanas', (SELECT count(*) FROM prestamos.prestamos p
    LEFT JOIN usuarios.usuarios u ON u.id=p.usuario_id WHERE u.id IS NULL)
    + (SELECT count(*) FROM prestamos.solicitudes_espera s
       LEFT JOIN usuarios.usuarios u ON u.id=s.usuario_id
       LEFT JOIN catalogo.libros l ON l.id=s.libro_id WHERE u.id IS NULL OR l.id IS NULL),
  'replicasPendientes', (SELECT count(*) FROM catalogo.ejemplares e
    FULL JOIN prestamos.ejemplares_circulacion c ON c.ejemplar_id=e.id
    WHERE e.libro_id IS DISTINCT FROM c.libro_id OR e.estado IS DISTINCT FROM c.estado
       OR e.activo IS DISTINCT FROM c.activo OR e.version_circulacion IS DISTINCT FROM c.version),
  'outboxPendiente', (SELECT count(*) FROM prestamos.outbox_ejemplares)
);
