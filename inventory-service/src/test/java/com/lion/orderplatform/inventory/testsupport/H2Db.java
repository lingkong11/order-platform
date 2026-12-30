package com.lion.orderplatform.inventory.testsupport;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * H2 内存库（MODE=MySQL）+ MyBatis-Plus + Spring 事务的测试夹具：
 * 不启动 Spring 容器、不依赖 Docker，即可用真实 SQL / 唯一约束 / 条件更新 / 事务回滚 做并发测试。
 */
public final class H2Db implements AutoCloseable {

    private final JdbcDataSource dataSource;
    private final MybatisConfiguration configuration;
    private final SqlSessionTemplate sqlSessionTemplate;
    private final TransactionTemplate txTemplate;

    private H2Db(String name) {
        this.dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + name + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=20000");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        try {
            this.configuration = new MybatisConfiguration();
            configuration.setMapUnderscoreToCamelCase(true);
            GlobalConfigUtils.setGlobalConfig(configuration, GlobalConfigUtils.defaults());
            MybatisSqlSessionFactoryBean factoryBean = new MybatisSqlSessionFactoryBean();
            factoryBean.setDataSource(dataSource);
            factoryBean.setConfiguration(configuration);
            SqlSessionFactory factory = factoryBean.getObject();
            this.sqlSessionTemplate = new SqlSessionTemplate(factory);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to init H2 MyBatis session factory", e);
        }
        this.txTemplate = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    /** 创建一个独立命名的内存库（同一 JVM 多次调用请用不同 name）。 */
    public static H2Db start(String name) {
        return new H2Db(name);
    }

    public H2Db registerMappers(Class<?>... mapperTypes) {
        for (Class<?> mapperType : mapperTypes) {
            configuration.addMapper(mapperType);
        }
        return this;
    }

    public H2Db runScript(String classpathLocation) {
        try (Connection conn = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(conn, new ClassPathResource(classpathLocation));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to run script " + classpathLocation, e);
        }
        return this;
    }

    public <T> T mapper(Class<T> mapperType) {
        return sqlSessionTemplate.getMapper(mapperType);
    }

    /** 在真实事务中执行（异常回滚），等价于 @Transactional(rollbackFor = Exception.class)。 */
    public <T> T inTx(Supplier<T> action) {
        return txTemplate.execute(status -> action.get());
    }

    public void inTx(Runnable action) {
        txTemplate.executeWithoutResult(status -> action.run());
    }

    /** 执行 DML/DDL（自动提交）。 */
    public void exec(String sql) {
        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
            st.execute(sql);
        } catch (Exception e) {
            throw new IllegalStateException("SQL failed: " + sql, e);
        }
    }

    public int count(String sql) {
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        } catch (Exception e) {
            throw new IllegalStateException("SQL failed: " + sql, e);
        }
    }

    public List<Map<String, Object>> query(String sql) {
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            List<Map<String, Object>> rows = new ArrayList<>();
            ResultSetMetaData meta = rs.getMetaData();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    row.put(meta.getColumnLabel(i).toLowerCase(), rs.getObject(i));
                }
                rows.add(row);
            }
            return rows;
        } catch (Exception e) {
            throw new IllegalStateException("SQL failed: " + sql, e);
        }
    }

    public long singleLong(String sql) {
        Object value = query(sql).get(0).values().iterator().next();
        return value == null ? 0L : ((Number) value).longValue();
    }

    @Override
    public void close() {
        exec("DROP ALL OBJECTS");
    }
}
