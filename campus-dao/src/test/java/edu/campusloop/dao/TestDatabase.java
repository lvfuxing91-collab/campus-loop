package edu.campusloop.dao;

import edu.campusloop.dao.db.DatabaseManager;
import edu.campusloop.dao.db.SchemaInitializer;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;

public final class TestDatabase {

    private TestDatabase() {
    }

    public static DatabaseManager create(TemporaryFolder folder) throws IOException {
        DatabaseManager database = new DatabaseManager(folder.newFile().toPath());
        SchemaInitializer.initialize(database);
        return database;
    }
}
