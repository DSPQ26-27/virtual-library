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
 * V14 (#101): el monolito deja de depender de la tabla {@code usuarios}, que pasa al servicio de
 * Usuarios (esquema propio). Se eliminan las claves foráneas
 * {@code prestamos.usuario_id} y {@code solicitudes_espera.usuario_id} hacia {@code usuarios};
 * las columnas se quedan como ids sin FK.
 *
 * <p>Es una migración Java porque las restricciones se crearon sin nombre (V8, V12): PostgreSQL
 * las llama {@code <tabla>_usuario_id_fkey} y H2 les da otro nombre. Se buscan en los metadatos JDBC,
 * así que funciona igual en las dos bases de datos.
 *
 * <p>La tabla {@code usuarios} NO se borra aquí: se eliminará en una migración posterior, cuando sus
 * datos se hayan copiado al servicio de Usuarios (scripts/migrar-usuarios.ps1). El monolito ya no la
 * mapea ni la consulta.
 */
public class V14__desacoplar_usuarios extends BaseJavaMigration {

    private static final List<String> TABLAS = List.of("prestamos", "solicitudes_espera");

    @Override
    public void migrate(Context context) throws Exception {
        Connection conexion = context.getConnection();
        DatabaseMetaData metadatos = conexion.getMetaData();
        for (String tabla : TABLAS) {
            for (String restriccion : clavesHaciaUsuarios(conexion, metadatos, tabla)) {
                try (Statement sentencia = conexion.createStatement()) {
                    sentencia.execute("ALTER TABLE " + tabla + " DROP CONSTRAINT "
                        + citar(metadatos, restriccion));
                }
            }
        }
    }

    static List<String> clavesHaciaUsuarios(Connection conexion, DatabaseMetaData metadatos, String tabla)
            throws SQLException {
        String nombre = metadatos.storesUpperCaseIdentifiers() ? tabla.toUpperCase(Locale.ROOT) : tabla;
        List<String> restricciones = new ArrayList<>();
        try (ResultSet claves = metadatos.getImportedKeys(conexion.getCatalog(), conexion.getSchema(), nombre)) {
            while (claves.next()) {
                String referenciada = claves.getString("PKTABLE_NAME");
                String restriccion = claves.getString("FK_NAME");
                if ("usuarios".equalsIgnoreCase(referenciada) && restriccion != null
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
