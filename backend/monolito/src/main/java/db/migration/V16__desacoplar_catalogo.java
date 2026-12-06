package db.migration;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * V16 (#102): el catálogo pasa al servicio de Catálogo (esquema propio) y el monolito solo conserva la
 * circulación ({@code ejemplares_circulacion}), que ya es la fuente de verdad de la disponibilidad.
 * <ol>
 *   <li>Copia el código de cada ejemplar en {@code ejemplares_circulacion.codigo} (se muestra en los
 *       préstamos sin preguntar a Catálogo).</li>
 *   <li>Quita las claves foráneas {@code prestamos.ejemplar_id -> ejemplares} y
 *       {@code solicitudes_espera.libro_id -> libros}: son ids de otro servicio.</li>
 *   <li>Añade la única FK local: {@code prestamos.ejemplar_id -> ejemplares_circulacion}.</li>
 * </ol>
 *
 * <p>Las tablas {@code libros}, {@code ejemplares}, {@code materias} y {@code libro_materias} NO se borran:
 * quedan sin uso (con un comentario) hasta copiar sus datos al esquema de Catálogo
 * (scripts/migrar-catalogo.ps1). Es Java, como la V14, porque las FK se crearon sin nombre y PostgreSQL y
 * H2 les dan nombres distintos: se buscan en los metadatos JDBC.
 */
public class V16__desacoplar_catalogo extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection conexion = context.getConnection();
        DatabaseMetaData metadatos = conexion.getMetaData();
        try (Statement sentencia = conexion.createStatement()) {
            sentencia.execute("ALTER TABLE ejemplares_circulacion ADD COLUMN codigo VARCHAR(50)");
            sentencia.execute("UPDATE ejemplares_circulacion SET codigo = "
                + "(SELECT e.codigo FROM ejemplares e WHERE e.id = ejemplares_circulacion.ejemplar_id)");
        }
        borrarClaves(conexion, metadatos, "prestamos", "ejemplares");
        borrarClaves(conexion, metadatos, "solicitudes_espera", "libros");
        try (Statement sentencia = conexion.createStatement()) {
            sentencia.execute("ALTER TABLE prestamos ADD CONSTRAINT fk_prestamos_circulacion "
                + "FOREIGN KEY (ejemplar_id) REFERENCES ejemplares_circulacion (ejemplar_id)");
            for (String tabla : List.of("libros", "ejemplares", "materias", "libro_materias")) {
                sentencia.execute("COMMENT ON TABLE " + tabla + " IS 'Sin uso desde V16: el catálogo es del "
                    + "servicio de Catálogo (esquema catalogo). Se conserva hasta migrar sus datos.'");
            }
        }
    }

    private static void borrarClaves(Connection conexion, DatabaseMetaData metadatos, String tabla,
            String referenciada) throws SQLException {
        for (String restriccion : claves(conexion, metadatos, tabla, referenciada)) {
            try (Statement sentencia = conexion.createStatement()) {
                sentencia.execute("ALTER TABLE " + tabla + " DROP CONSTRAINT " + citar(metadatos, restriccion));
            }
        }
    }

    static List<String> claves(Connection conexion, DatabaseMetaData metadatos, String tabla, String referenciada)
            throws SQLException {
        String nombre = metadatos.storesUpperCaseIdentifiers() ? tabla.toUpperCase(Locale.ROOT) : tabla;
        List<String> restricciones = new ArrayList<>();
        try (ResultSet claves = metadatos.getImportedKeys(conexion.getCatalog(), conexion.getSchema(), nombre)) {
            while (claves.next()) {
                String destino = claves.getString("PKTABLE_NAME");
                String restriccion = claves.getString("FK_NAME");
                if (referenciada.equalsIgnoreCase(destino) && restriccion != null
                        && !restricciones.contains(restriccion)) {
                    restricciones.add(restriccion);
                }
            }
        }
        return restricciones;
    }

    private static String citar(DatabaseMetaData metadatos, String identificador) throws SQLException {
        String comilla = metadatos.getIdentifierQuoteString().trim();
        return comilla + identificador.replace(comilla, comilla + comilla) + comilla;
    }
}
