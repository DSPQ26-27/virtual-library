# US15 — Persistencia y generación de avisos (#145)

Primera de las tres tareas: implementada en `backend/prestamos-service`, paquete
`aviso`. La consulta por API y la interfaz React quedan para las siguientes tareas.

## Modelo y generación

`Aviso` guarda id, destinatario, préstamo, tipo, mensaje, fecha, estado de lectura
y clave del evento. El destinatario es un id de Usuarios, sin FK entre servicios.
Los avisos nuevos son no leídos. `marcarLeido()` cambia el estado del modelo;
todavía no se expone por HTTP.

| Tipo | Cuándo se genera |
|---|---|
| `PRESTAMO_REALIZADO` | Al confirmar un préstamo, incluido el creado al asignar una reserva. |
| `VENCIMIENTO_PROXIMO` | Para préstamos activos que vencen después del momento de revisión y hasta tres días después, inclusive. |
| `DEVOLUCION_REALIZADA` | Al confirmar la devolución, para el propietario del préstamo devuelto. |
| `RESERVA_DISPONIBLE` | Cuando el flujo FIFO asigna el ejemplar devuelto al siguiente estudiante elegible. |

La asignación de una reserva produce dos avisos de tipos distintos: confirma el
nuevo préstamo y comunica la disponibilidad de la reserva. Los estudiantes
inactivos o no elegibles que se omiten en la cola no reciben esos avisos.

Los mensajes usan el código del ejemplar y su vencimiento, datos locales de
Préstamos; la generación no necesita nuevas llamadas a Usuarios ni a Catálogo.
Se guarda el mensaje como texto histórico, junto con su fecha de creación.

## Transacciones y duplicados

- Los avisos de préstamo, devolución y reserva se guardan en la misma transacción
  que la operación. Si se revierte, también se revierten los avisos.
- Se utiliza el bloqueo existente `coordinacion_prestamos`, también durante las
  revisiones de vencimientos, para serializar ejecuciones entre instancias.
- La clave única combina tipo y préstamo. Para vencimientos incluye además el
  número de renovación: se avisa una vez por cada vencimiento, sin impedir otro
  aviso cuando se acerca la nueva fecha tras renovar.
- Repetir un evento conserva el aviso original y su estado de lectura.

Flyway `V5__crear_avisos.sql` crea la tabla, la restricción única, las validaciones
y los índices de destinatario/lectura/fecha y estado/vencimiento. La FK al préstamo
es local. La devolución conserva préstamo y avisos; un borrado físico del préstamo
elimina sus avisos mediante `ON DELETE CASCADE`.

## Revisión automática de vencimientos

La primera revisión se ejecuta a los cinco segundos del arranque; las siguientes,
cada hora. No avisa de préstamos ya vencidos, devueltos o cancelados. El plazo de
tres días es la decisión inicial para esta tarea y no cambia la fecha del préstamo.

- `avisos.intervalo` / variable `AVISOS_INTERVALO`: intervalo, por defecto `1h`.
- `avisos.retraso-inicial`: espera inicial, por defecto `5s`.
- `avisos.vencimientos-automaticos=false`: desactiva solo la revisión programada;
  los avisos de las operaciones siguen generándose.

El trabajo programado del outbox vive en su configuración condicional para que
ambos planificadores puedan activarse independientemente. Las pruebas desactivan
los trabajos de fondo y controlan el momento de revisión explícitamente.

## Pruebas

Desde `backend`, con Java 21 y Maven:

```powershell
mvn --batch-mode --no-transfer-progress -pl prestamos-service -am verify
```

Para incluir PostgreSQL 17 real mediante Testcontainers, con Docker activo:

```powershell
mvn --batch-mode --no-transfer-progress -pl prestamos-service -am "-Dtest=*Tests,*Postgres*IT" verify
```

Se añaden ocho pruebas de integración/persistencia en `AvisoIntegrationTests`,
dos casos de planificación en `PlanificadoresTests` y dos pruebas PostgreSQL en
`PostgresAvisosIT`. Cubren los cuatro tipos, los límites del plazo, duplicados,
lectura persistente, renovaciones, rollback, planificación independiente y dos
revisiones simultáneas. Las bases son de pruebas; no se usan los datos locales.

Verificación del 9 de diciembre de 2026: 276 tests correctos (249 de Préstamos,
incluidos 25 PostgreSQL, y 27 de Seguridad común), ninguno fallido u omitido.
Se añaden 12 tests. `verify` y JaCoCo pasan con un 98,48 % de cobertura de líneas
en Préstamos. Los contenedores temporales se han eliminado al finalizar.
