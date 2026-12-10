-- Reproduccion sin modificar tablas: PostgreSQL 17.11, configuracion del ensayo.
-- Ejecutar con psql -v ON_ERROR_STOP=1 en una base de pruebas.
DO $$
DECLARE
    titulo text := U&'\0130ran';
    consulta_java text := U&'i\0307ran';
    consulta_preparada text := lower(titulo);
BEGIN
    IF position(consulta_java IN lower(titulo)) <> 0 THEN
        RAISE EXCEPTION 'Esta configuracion no reproduce la diferencia Unicode del ensayo';
    END IF;
    IF position(consulta_preparada IN lower(titulo)) = 0 THEN
        RAISE EXCEPTION 'La consulta preparada deberia encontrar el titulo';
    END IF;
END $$;
