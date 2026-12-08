-- US18 (#155): el máximo de renovaciones es configurable (0-10, ver configuracion_prestamos), así que el
-- límite fijo de 2 de la V1 se amplía a 10. Las migraciones ya aplicadas no se modifican: va en una nueva.
ALTER TABLE prestamos DROP CONSTRAINT ck_prestamos_renovaciones;
ALTER TABLE prestamos ADD CONSTRAINT ck_prestamos_renovaciones CHECK (numero_renovaciones BETWEEN 0 AND 10);
