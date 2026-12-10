# Refuerzo de cobertura — #116 (principal #114)

## Qué se revisó

Se revisaron los informes JaCoCo de los seis módulos con código. La referencia anterior es la ejecución completa documentada en [pruebas por servicio](pruebas-por-servicio.md): 546 casos JUnit y más del 80 % de líneas en todos los módulos. El mínimo del POM es de **líneas por módulo**, no un umbral del 80 % para cada clase ni para ramas.

La tarea conserva ese mínimo y refuerza huecos concretos sin modificar código de producción, excluir clases ni bajar el control JaCoCo.

## Reglas de préstamo y sus pruebas

Todas están en `backend/prestamos-service/src/test/java/com/biblioteca/prestamos/prestamo`.

| Regla inicial | Evidencia |
| --- | --- |
| 30 días | `PrestamoServiceUnitTests.prestaConCuatroPrestamosActivos` compara el vencimiento con la fecha de préstamo más 30 días. `PrestamoPersistenceIntegrationTests.unPrestamoNuevoEstaActivoYVenceA30Dias` lo verifica con persistencia. |
| Máximo de 5 activos | Se admite el quinto cuando hay cuatro y se rechaza al tener cinco. Se añade `conMasDeCincoActivosTambienSeRechazaAntesDeBuscarUnaCopia`: también rechaza seis, sin escrituras ni consultas de disponibilidad. |
| Máximo de 2 renovaciones | Las pruebas previas admiten la primera y segunda y rechazan la tercera. Se añade el recorrido completo `Renovacion.dosRenovacionesConsecutivasSumanSesentaDiasYLaTerceraNoCambiaNada`: ejecuta dos renovaciones sobre el mismo préstamo y comprueba que la tercera no altera fecha ni contador. |
| Bloqueo por vencidos | Se refuerza `rechazaPrestamosVencidosSinGuardar`: transacción revertida, copia libre y ninguna llamada a circulación, avisos, outbox ni catálogo. `Renovacion.rechazaEstudianteConOtroPrestamoVencidoSinModificarPrestamo` cubre además la renovación. |

30/5/2 son los valores iniciales. Se conservan las pruebas existentes de configuración distinta (14 días, otro máximo de activos y cero/una/más renovaciones): la tarea no convierte las reglas configurables en constantes.

## Huecos reforzados

- `PrestamoServiceUnitTests`: una restricción de integridad al insertar se traduce en `SinEjemplaresDisponiblesException`; la transacción se marca para revertir y no genera avisos ni outbox. El rollback SQL real sigue siendo responsabilidad de las integraciones PostgreSQL, no de Mockito.
- `EjemplarCirculacionUnitTests`: un estado desconocido o nulo no cambia el ejemplar; repetir estado no incrementa versión; código nulo conserva el anterior; ejemplares inactivos, prestados o de libro retirado no son prestables.
- `SeguridadComunIntegrationTests`: usa la cadena real de Spring Security para rechazar una petición anónima y permitir una cookie JWT válida, sin crear sesión. Antes la clase tenía 45,45 % de líneas en el informe de la librería común, aunque otros servicios ejercitaban la cadena.
- `EjecutorConfigUnitTests`: ejecución en el hilo solicitante o en un único hilo de fondo según configuración. Espera con Future y timeout; cierra el ejecutor para no dejar hilos abiertos. Antes: 33,33 % de líneas y 50 % de ramas.
- `ImportacionUnitTests`: estados pendientes/en curso/finalizados y límite de errores: guarda los primeros 50 y resume los restantes. Antes: 25 % de ramas.

Se mantienen nombres `ClaseUnitTests` y `ClaseIntegrationTests`, un fichero por clase probada. Las renovaciones permanecen dentro del grupo `@Nested Renovacion` de PrestamoService. No se crean tests de getters o de métodos main solo para aumentar un porcentaje.

## Reproducir

Java 21 y Docker Desktop arrancado. Desde `backend`:

```powershell
.\mvnw.cmd --batch-mode --no-transfer-progress clean verify
```

Incluye unitarias, integración H2/HTTP y PostgreSQL Testcontainers. El filtro opcional de unitarias no sustituye esta comprobación completa. JaCoCo mantiene el mínimo del 80 % en verify.

Informes regenerados:

- Por módulo: `backend/<modulo>/target/site/jacoco/index.html` y `jacoco.xml`.
- Casos JUnit: `backend/<modulo>/target/surefire-reports`.
- Agregado: `backend/jacoco-report/target/site/jacoco-aggregate/index.html`.

## Resultado

Ejecución completa del **11/12/2026**: **BUILD SUCCESS**, Java Temurin 21.0.12.1, Docker Desktop 29.9.2 y PostgreSQL 17.11 de Testcontainers. El filtro focalizado pasó primero; la tabla siguiente procede exclusivamente de `clean verify` completo. La referencia anterior procede del resultado de #115 documentado en pruebas por servicio.

| Módulo | Casos JUnit | Líneas antes | Líneas después | Líneas cubiertas / totales |
| --- | ---: | ---: | ---: | ---: |
| comun-seguridad | 29 | 97,0 % | 100,0 % | 200 / 200 |
| gateway | 21 | 88,17 % | 88,17 % | 82 / 93 |
| usuarios-service | 64 | 97,99 % | 97,99 % | 244 / 249 |
| catalogo-service | 118 | 97,79 % | 97,79 % | 486 / 497 |
| prestamos-service | 289 | 98,57 % | 99,09 % | 761 / 768 |
| importacion-service | 38 | 94,49 % | 96,06 % | 366 / 381 |

**559 casos JUnit**, sin fallos, errores ni omisiones: 13 casos nuevos respecto a los 546 de #115. Todos los módulos conservan al menos el 80 % de líneas y pasan `jacoco:check`. El agregado también se regenera.

### Clases reforzadas

| Clase | Líneas después | Ramas después |
| --- | ---: | ---: |
| SeguridadComun | 100,0 % | — |
| EjemplarCirculacion | 96,15 % | 100,0 % |
| PrestamoService | 100,0 % | 98,28 % |
| Importacion | 95,45 % | 100,0 % |
| EjecutorConfig | 100,0 % | 100,0 % |

Las ramas se informan aparte; no se ha cambiado el umbral del POM para convertirlo en un control por ramas. Quedan ramas defensivas, como el rechazo de un préstamo activo que ya tuviera fecha de devolución (estado que la restricción SQL impide persistir). No se afirma cobertura del 100 % del backend. Los métodos main de arranque no se ejercitan artificialmente para elevar una clase pequeña; las integraciones sí arrancan sus contextos Spring.

Los logs locales están en `output/tests-116-focalizadas.log` y `output/tests-116-completas.log`; la comparación extraída del XML, en `output/cobertura-116-antes.json` y `output/cobertura-116-despues.json`. Estos archivos de trabajo no se incluyen en el commit; las cifras y comandos quedan recogidos aquí.
