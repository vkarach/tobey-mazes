package sk.tuke.gamestudio.service.impl.JDBC;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

public class ConnectionManager {
    private static final Properties CONFIG = loadConfig();

    private ConnectionManager() {}

    static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(
                CONFIG.getProperty("spring.datasource.url"),
                CONFIG.getProperty("spring.datasource.username"),
                CONFIG.getProperty("spring.datasource.password"));
    }

    private static Properties loadConfig() {
        Properties config = new Properties();
        try (InputStream in = ConnectionManager.class.getResourceAsStream("/application.properties")) {
            if (in == null) throw new IllegalStateException("application.properties is missing, copy the .example file");
            config.load(in);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read application.properties", e);
        }
        return config;
    }
}
