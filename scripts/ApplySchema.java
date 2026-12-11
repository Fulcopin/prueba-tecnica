import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

/**
 * Aplica un script .sql sobre PostgreSQL usando el driver JDBC.
 * Pensado para este ambiente portable, que no incluye el cliente psql.
 *
 * Uso:
 *   java -cp <postgresql.jar> scripts/ApplySchema.java backend-qph/sales_schema.sql
 */
public class ApplySchema {

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("Uso: ApplySchema <archivo.sql>");
            System.exit(2);
        }

        String url = System.getenv().getOrDefault("DB_URL", "jdbc:postgresql://localhost:5432/products_db");
        String user = System.getenv().getOrDefault("DB_USER", "keycloak");
        String password = System.getenv().getOrDefault("DB_PASSWORD", "password");

        String script = Files.readString(Path.of(args[0]), StandardCharsets.UTF_8);

        try (Connection connection = DriverManager.getConnection(url, user, password);
             Statement statement = connection.createStatement()) {

            for (String fragment : script.split(";")) {
                String sql = fragment.trim();
                if (sql.isEmpty()) {
                    continue;
                }
                statement.execute(sql);
                System.out.println("OK: " + sql.lines().findFirst().orElse(""));
            }
        }

        System.out.println("Esquema aplicado correctamente.");
    }
}
