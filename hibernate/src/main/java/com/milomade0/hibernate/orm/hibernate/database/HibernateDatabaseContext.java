package com.milomade0.hibernate.orm.hibernate.database;

import com.milomade0.hibernate.orm.jpa.database.JpaDatabaseContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.cfg.Configuration;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * Hibernate implementation of the BrickORM database context.
 *
 * <p>This keeps the simple BrickORM async helper API, but uses Hibernate/JPA under the hood
 * instead of Ebean. No Ebean enhancer or ebean.mf is required.</p>
 */
public abstract class HibernateDatabaseContext implements JpaDatabaseContext {

    private final String dataSourceName;
    private final EntityManagerFactory entityManagerFactory;
    private final ExecutorService executorService;

    public HibernateDatabaseContext(HibernateConfig config, String dataSourceName) {
        this(config, dataSourceName, 15);
    }

    public HibernateDatabaseContext(HibernateConfig config, String dataSourceName, int poolSize) {
        this.dataSourceName = dataSourceName;
        this.executorService = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable);
            thread.setName("BrickORM-Hibernate-" + dataSourceName + "-" + thread.getId());
            thread.setDaemon(true);
            return thread;
        });

        ClassLoader originalContextClassLoader = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(this.getClass().getClassLoader());

        try {
            Configuration configuration = new Configuration();
            configuration.setProperties(properties(config, dataSourceName, poolSize));
            Arrays.stream(applicableClasses()).forEach(configuration::addAnnotatedClass);
            this.entityManagerFactory = configuration.buildSessionFactory();
        } finally {
            Thread.currentThread().setContextClassLoader(originalContextClassLoader);
        }
    }

    private Properties properties(HibernateConfig config, String dataSourceName, int poolSize) {
        Properties properties = new Properties();

        properties.put(AvailableSettings.SESSION_FACTORY_NAME, dataSourceName);
        properties.put(AvailableSettings.JAKARTA_JDBC_URL, config.dsn);
        properties.put(AvailableSettings.JAKARTA_JDBC_USER, config.username == null ? "" : config.username);
        properties.put(AvailableSettings.JAKARTA_JDBC_PASSWORD, config.password == null ? "" : config.password);

        if (config.driver != null && !config.driver.isBlank()) {
            properties.put(AvailableSettings.JAKARTA_JDBC_DRIVER, config.driver);
        }

        properties.put(AvailableSettings.CONNECTION_PROVIDER, "org.hibernate.hikaricp.internal.HikariCPConnectionProvider");
        properties.put("hibernate.hikari.poolName", dataSourceName);
        properties.put("hibernate.hikari.maximumPoolSize", String.valueOf(poolSize));
        properties.put("hibernate.hikari.minimumIdle", "1");

        properties.put(AvailableSettings.HBM2DDL_AUTO, config.ddlAuto == null ? "update" : config.ddlAuto);
        properties.put(AvailableSettings.SHOW_SQL, String.valueOf(config.showSql));
        properties.put(AvailableSettings.FORMAT_SQL, String.valueOf(config.formatSql));
        properties.put(AvailableSettings.GLOBALLY_QUOTED_IDENTIFIERS, "true");

        return properties;
    }

    /**
     * Must be overridden, used to specify all entity/converter classes for this database context.
     *
     * @return array of classes
     */
    protected abstract Class<?>[] applicableClasses();

    public final String dataSourceName() {
        return dataSourceName;
    }

    public final EntityManagerFactory entityManagerFactory() {
        return entityManagerFactory;
    }

    public final void shutdown() {
        if (entityManagerFactory != null && entityManagerFactory.isOpen()) {
            entityManagerFactory.close();
        }
        executorService.shutdownNow();
    }

    private <T> CompletableFuture<T> async(Supplier<T> supplier) {
        return CompletableFuture.supplyAsync(supplier, executorService)
                .exceptionally(ex -> {
                    ex.printStackTrace();
                    return null;
                });
    }

    private CompletableFuture<Void> async(Runnable runnable) {
        return async(() -> {
            runnable.run();
            return null;
        });
    }

    public CompletableFuture<Void> transactionAsync(BiConsumer<EntityManager, EntityTransaction> consumer) {
        return async(() -> {
            EntityManager entityManager = entityManagerFactory.createEntityManager();
            EntityTransaction transaction = entityManager.getTransaction();

            try {
                transaction.begin();
                consumer.accept(entityManager, transaction);
                transaction.commit();
            } catch (RuntimeException ex) {
                if (transaction.isActive()) {
                    transaction.rollback();
                }
                throw ex;
            } finally {
                entityManager.close();
            }
        });
    }

    @Override
    public <T> CompletableFuture<T> mergeAsync(T object) {
        return async(() -> {
            EntityManager entityManager = entityManagerFactory.createEntityManager();
            EntityTransaction transaction = entityManager.getTransaction();

            try {
                transaction.begin();
                T merged = entityManager.merge(object);
                entityManager.flush();
                transaction.commit();
                return merged;
            } catch (RuntimeException ex) {
                if (transaction.isActive()) {
                    transaction.rollback();
                }
                throw ex;
            } finally {
                entityManager.close();
            }
        });
    }

    @Override
    public CompletableFuture<Void> queryBuilderAsync(BiConsumer<EntityManager, CriteriaBuilder> consumer) {
        return async(() -> {
            EntityManager entityManager = entityManagerFactory.createEntityManager();
            try {
                consumer.accept(entityManager, entityManager.getCriteriaBuilder());
            } finally {
                entityManager.close();
            }
        });
    }

    @Override
    public <T> CompletableFuture<T> queryBuilderAsync(BiFunction<EntityManager, CriteriaBuilder, T> func) {
        return async(() -> {
            EntityManager entityManager = entityManagerFactory.createEntityManager();
            try {
                return func.apply(entityManager, entityManager.getCriteriaBuilder());
            } finally {
                entityManager.close();
            }
        });
    }

    @Override
    public final CompletableFuture<Void> persistAsync(Object... objects) {
        return persistAsync(List.of(objects));
    }

    @Override
    public CompletableFuture<Void> persistAsync(Collection<Object> objects) {
        return transactionAsync((entityManager, transaction) -> {
            for (Object object : objects) {
                entityManager.merge(object);
            }
            entityManager.flush();
        });
    }

    @Override
    public final CompletableFuture<Void> removeAsync(Object... objects) {
        return removeAsync(List.of(objects));
    }

    @Override
    public final CompletableFuture<Void> removeAsync(Collection<Object> objects) {
        return transactionAsync((entityManager, transaction) -> {
            for (Object object : objects) {
                Object managed = entityManager.contains(object) ? object : entityManager.merge(object);
                entityManager.remove(managed);
            }
            entityManager.flush();
        });
    }

    @Override
    public <T> CompletableFuture<T> findAsync(Class<T> entityType, Object id) {
        return async(() -> {
            EntityManager entityManager = entityManagerFactory.createEntityManager();
            try {
                return entityManager.find(entityType, id);
            } finally {
                entityManager.close();
            }
        });
    }

    @Override
    public <T> CompletableFuture<List<T>> findAllAsync(Class<T> entityType) {
        return findAllAsync(entityType, (builder, root, query) -> query);
    }

    @Override
    public <T> CompletableFuture<List<T>> findAllAsync(Class<T> entityType, FindAllModifier<T> modifier) {
        return async(() -> {
            EntityManager entityManager = entityManagerFactory.createEntityManager();
            try {
                CriteriaBuilder builder = entityManager.getCriteriaBuilder();
                CriteriaQuery<T> query = builder.createQuery(entityType);
                Root<T> root = query.from(entityType);
                query.select(root);

                CriteriaQuery<T> modifiedQuery = modifier.modify(builder, root, query);
                return entityManager.createQuery(modifiedQuery).getResultList();
            } finally {
                entityManager.close();
            }
        });
    }

    @Override
    public <T> CompletableFuture<List<T>> findAllWhereAsync(Class<T> entityType, String field, Object value) {
        return findAllWhereAsync(entityType, (builder, root) -> predicate(builder, root, field, value));
    }

    @Override
    public <T> CompletableFuture<List<T>> findAllWhereAsync(Class<T> entityType, BiFunction<CriteriaBuilder, Root<T>, Predicate> modifier) {
        return async(() -> {
            EntityManager entityManager = entityManagerFactory.createEntityManager();
            try {
                CriteriaBuilder builder = entityManager.getCriteriaBuilder();
                CriteriaQuery<T> query = builder.createQuery(entityType);
                Root<T> root = query.from(entityType);

                query.select(root).where(modifier.apply(builder, root));
                return entityManager.createQuery(query).getResultList();
            } finally {
                entityManager.close();
            }
        });
    }

    @Override
    public <T> CompletableFuture<T> findWhereAsync(Class<T> entityType, String field, Object value) {
        return async(() -> {
            EntityManager entityManager = entityManagerFactory.createEntityManager();
            try {
                CriteriaBuilder builder = entityManager.getCriteriaBuilder();
                CriteriaQuery<T> query = builder.createQuery(entityType);
                Root<T> root = query.from(entityType);

                query.select(root).where(predicate(builder, root, field, value));

                TypedQuery<T> typedQuery = entityManager.createQuery(query);
                typedQuery.setMaxResults(1);

                List<T> result = typedQuery.getResultList();
                return result.isEmpty() ? null : result.get(0);
            } finally {
                entityManager.close();
            }
        });
    }

    private <T> Predicate predicate(CriteriaBuilder builder, Root<T> root, String field, Object value) {
        if (value instanceof String string) {
            return builder.equal(builder.lower(root.get(field).as(String.class)), string.toLowerCase());
        }
        return builder.equal(root.get(field), value);
    }

    public CompletableFuture<Void> refreshAsync(Object entity) {
        return async(() -> {
            EntityManager entityManager = entityManagerFactory.createEntityManager();
            try {
                Object managed = entityManager.contains(entity) ? entity : entityManager.merge(entity);
                entityManager.refresh(managed);
            } finally {
                entityManager.close();
            }
        });
    }
}
