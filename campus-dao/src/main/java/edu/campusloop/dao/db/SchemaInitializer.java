package edu.campusloop.dao.db;

import edu.campusloop.core.exception.DataAccessException;

import java.io.IOException;
import java.io.InputStream;

public final class SchemaInitializer {

    private SchemaInitializer() {
    }

    public static void initialize(DatabaseManager database) {
        try (InputStream schema = requireResource("/db/schema.sql");
             InputStream seed = requireResource("/db/seed.sql")) {
            String schemaSql = database.readScript(schema, "/db/schema.sql");
            String seedSql = database.readScript(seed, "/db/seed.sql");
            database.inTransaction(connection -> {
                database.executeScript(connection, schemaSql, "/db/schema.sql");
                database.executeScript(connection, seedSql, "/db/seed.sql");
                return null;
            });
        } catch (IOException e) {
            throw new DataAccessException("读取数据库脚本失败", e);
        }
    }

    private static InputStream requireResource(String resource) {
        InputStream input = SchemaInitializer.class.getResourceAsStream(resource);
        if (input == null) {
            throw new IllegalStateException("缺少数据库脚本资源：" + resource);
        }
        return input;
    }
}
