package com.milomade0.hibernate.orm.hibernate.database;

import com.milomade0.hibernate.orm.api.database.DatabaseConfig;

/**
 * Database configuration for the Hibernate backend.
 */
public class HibernateConfig extends DatabaseConfig {

    /**
     * Hibernate schema strategy. Common values: none, validate, update, create, create-drop.
     * For Minecraft plugins, update is convenient during development.
     */
    public String ddlAuto = "update";

    /**
     * Log generated SQL statements.
     */
    public boolean showSql = false;

    /**
     * Format logged SQL statements.
     */
    public boolean formatSql = false;

}
