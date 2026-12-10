# Concurrencia, seguridad y recuperación — #117

Tarea principal #114; relacionada con la lista FIFO #10. Se mantiene la organización de #115 y el refuerzo de cobertura #116.

## Qué comprueba cada prueba

| Criterio | Prueba y resultado exigido |
| --- | --- |
| N solicitudes sobre la última copia | `PostgresConcurrenciaIT.nPeticionesHttpSimultaneasSoloPrestanUnaVezElUltimoEjemplar`: N=3 y N=8. MockMvc, controladores, JWT, CSRF, servicio y PostgreSQL real. Exactamente una respuesta 201, N-1 respuestas 409, un préstamo activo, la copia PRESTADO y un único evento outbox. |
| FIFO con solicitudes concurrentes | Seis estudiantes se apuntan concurrentemente con todas las copias ocupadas. Se consulta el orden persistido por `fecha_solicitud, id`. Dos devoluciones simultáneas asignan solo a los dos primeros; los otros cuatro quedan pendientes y las asignaciones usan dos ejemplares distintos. |
| JWT, rol y CSRF | `PrestamoControllerSecurityIntegrationTests`: pedir, devolver, renovar y apuntarse a espera. Sin JWT pero con CSRF válido: 401. JWT de bibliotecario con CSRF: 403. JWT de estudiante sin CSRF: 403. Son 12 casos sobre controladores y cadena de seguridad reales. |
| Recuperación tras reinicio | `frontend/e2e/specs/recuperacion.spec.js`: registra un estudiante, autentica y pide un libro; detiene el proceso real de Préstamos, comprueba 503 y que Catálogo sigue respondiendo; vuelve a arrancar Préstamos con el mismo puerto, configuración y PostgreSQL. El préstamo conserva id y vencimiento, aparece una sola vez y puede devolverse. |

## Concurrencia y transacciones

Las operaciones arrancan mediante CountDownLatch: todos los trabajadores están preparados antes de soltar la señal. No se usan sleeps para decidir quién gana. Las pruebas de servicio toman conexiones PostgreSQL distintas y comprueban `pg_backend_pid()`.

Las peticiones HTTP de MockMvc dejan que el servicio gestione su propia transacción: no se envuelve cada petición en una transacción externa, porque el controlador transforma excepciones de negocio en respuestas HTTP y eso alteraría el comportamiento del rollback del test.

El FIFO se compara con el orden que quedó guardado, no con el índice del hilo ni el orden de lanzamiento desde Java. No se exige qué ejemplar concreto recibe cada uno de los dos primeros: sí que ambos son asignados antes que el tercero y que no comparten copia.

Se conservan los casos previos: doble devolución, préstamo frente a devolución, renovaciones concurrentes, cancelación frente a devolución, empates FIFO, espera del bloqueo pesimista y rollback con outbox. No se rebajan las aserciones de integridad.

N=3 y N=8 son casos de corrección concurrente, no una medición de capacidad ni una demostración matemática para cualquier N. La asignación la decide Préstamos sobre `ejemplares_circulacion`; la disponibilidad de Catálogo es una réplica actualizada por outbox.

## Recuperación real y aislamiento

Se reutiliza `frontend/e2e/run-isolated.mjs`: PostgreSQL 17 temporal en Docker, esquemas/roles y migraciones reales, Usuarios, Catálogo, Préstamos, Importación y Gateway como procesos Java reales, y Vite como entrada de la web. No se utiliza la base de desarrollo.

El control E2E solo escucha en localhost y exige un token aleatorio. Las acciones detener/arrancar solo se admiten para el proceso registrado de Préstamos de esta ejecución. No son endpoints de producción ni actúan sobre servicios ajenos.

El reinicio conserva la base y el secreto JWT. No es simplemente pausar/reanudar un proxy TCP: se termina el proceso hijo de Maven/Java y se vuelve a crear; la nueva instancia debe superar salud antes de continuar. La limpieza final termina sus procesos y elimina únicamente su contenedor PostgreSQL, tras comprobar su etiqueta.

Los puertos de aplicación se eligen disponibles entre 20000 y 29999 y sin repetir dentro de la ejecución: así se evita la colisión observada con conexiones salientes que usaban el rango efímero. Los puertos de PostgreSQL y del control siguen siendo temporales y están ya vinculados a sus servidores.

La prueba Playwright nueva usa peticiones HTTP reales por Vite y Gateway; no abre Chromium ni ejecuta React. Las pruebas de interfaz existentes mantienen los recorridos de navegador.

## Reproducir

Java 21, Maven y Docker Desktop arrancado. Desde `backend`:

```powershell
.\mvnw.cmd verify
```

Solo concurrencia y seguridad:

```powershell
.\mvnw.cmd -pl prestamos-service -am '-Dtest=PostgresConcurrenciaIT,PrestamoControllerSecurityIntegrationTests' test
```

Desde `frontend`, tras instalar dependencias con `npm ci`:

```powershell
npm run test:unit
npm run test:e2e -- recuperacion.spec.js
```

Si npm no está en PATH pero Node y las dependencias ya están disponibles: `node e2e/run-isolated.mjs recuperacion.spec.js`. El ejecutor necesita `mvn` en PATH para arrancar los servicios. La nueva spec entra automáticamente en la ejecución E2E de CI por estar en el directorio de Playwright.

Informes: `backend/<modulo>/target/surefire-reports`, `backend/<modulo>/target/site/jacoco`, agregado `backend/jacoco-report/target/site/jacoco-aggregate` y `frontend/playwright-report/e2e/index.html`. Logs locales de trabajo en `output/tests-117-*.log`, sin versionar.

## Verificación local

Batería completa `mvn verify`, 11/12/2026: **BUILD SUCCESS**, **574 casos JUnit**, sin fallos, errores ni omisiones. Incluye las 19 pruebas de PostgresConcurrenciaIT y las 12 de seguridad añadidas. Se mantiene la cobertura mínima del 80 % sin cambiar el POM.

| Módulo | Casos JUnit | Cobertura de líneas |
| --- | ---: | ---: |
| comun-seguridad | 29 | 100,0 % |
| gateway | 21 | 88,17 % |
| usuarios-service | 64 | 97,99 % |
| catalogo-service | 118 | 97,79 % |
| prestamos-service | 304 | 99,09 % |
| importacion-service | 38 | 96,06 % |

Frontend: `node --test frontend/tests/*.test.js`: **197 correctas**, incluidas las comprobaciones de autorización del control E2E y las acciones detener/arrancar.

Reinicio E2E, 11/12/2026: **1 passed (25,5 s)**. El test completo duró 24,7 s; esos tiempos no incluyen el arranque inicial de todos los servicios. El log registra dos instancias de Préstamos con PID distintos (11048 y 23268) en el mismo puerto: la segunda se creó después de detener la primera. Se observaron 503 durante la caída y respuestas correctas de consulta/devolución después del arranque; el préstamo conservó id y vencimiento, sin duplicados.

La limpieza terminó sin errores. Se instalaron las dependencias con el package-lock existente, sin modificarlo. Los fallos iniciales de preparación (transacción externa del test HTTP, colisión de puerto y dependencias locales ausentes) se resolvieron antes de esta ejecución correcta; no eran resultados válidos de recuperación de la aplicación.
