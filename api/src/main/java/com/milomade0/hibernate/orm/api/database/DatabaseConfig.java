package com.milomade0.hibernate.orm.api.database;

public class DatabaseConfig {

    public String dsn;
    public String driver;
    public String username;
    public String password;

    public DatabaseConfig() {
    }

    public DatabaseConfig(String dsn, String driver, String username, String password) {
        this.dsn = dsn;
        this.driver = driver;
        this.username = username;
        this.password = password;
    }
}