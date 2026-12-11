import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * Diagnóstico rápido de la tabla sales.
 *
 * Uso:
 *   java -cp <postgresql.jar> scripts/QuerySales.java
 */
public class QuerySales {

    public static void main(String[] args) throws Exception {
        String url = System.getenv().getOrDefault("DB_URL", "jdbc:postgresql://localhost:5432/products_db");
        String user = System.getenv().getOrDefault("DB_USER", "keycloak");
        String password = System.getenv().getOrDefault("DB_PASSWORD", "password");

        String sql = """
                select id, product_id, quantity, unit_price, subtotal, iva, total, sold_at
                from sales
                order by id desc
                limit 5
                """;

        try (Connection connection = DriverManager.getConnection(url, user, password);
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {

            System.out.printf("%-6s %-10s %-8s %-10s %-10s %-8s %-10s %s%n",
                    "id", "product_id", "cantidad", "unitario", "subtotal", "iva", "total", "fecha");
            while (rs.next()) {
                System.out.printf("%-6d %-10d %-8d %-10s %-10s %-8s %-10s %s%n",
                        rs.getLong("id"),
                        rs.getLong("product_id"),
                        rs.getInt("quantity"),
                        rs.getBigDecimal("unit_price"),
                        rs.getBigDecimal("subtotal"),
                        rs.getBigDecimal("iva"),
                        rs.getBigDecimal("total"),
                        rs.getTimestamp("sold_at"));
            }
        }
    }
}
