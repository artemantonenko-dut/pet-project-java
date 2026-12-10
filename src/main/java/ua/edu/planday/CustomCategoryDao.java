package ua.edu.planday;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public class CustomCategoryDao {
    private final Connection connection;

    public CustomCategoryDao(Connection connection) {
        this.connection = connection;
    }

    public void prepareTable() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("ALTER TABLE schedule_items ADD COLUMN IF NOT EXISTS custom_category VARCHAR(50)");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS custom_categories "
                    + "(id BIGSERIAL PRIMARY KEY, name VARCHAR(50) UNIQUE NOT NULL)");
        }
    }

    public List<String> findAll() throws SQLException {
        List<String> categories = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT name FROM custom_categories ORDER BY name")) {
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    categories.add(result.getString("name"));
                }
            }
        }
        return categories;
    }

    public boolean add(String name) throws SQLException {
        String cleanName = name.trim();
        if (findAll().contains(cleanName)) {
            return false;
        }
        String sql = "INSERT INTO custom_categories (name) VALUES (?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, cleanName);
            return statement.executeUpdate() == 1;
        }
    }
}
