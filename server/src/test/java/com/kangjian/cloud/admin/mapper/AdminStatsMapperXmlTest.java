package com.kangjian.cloud.admin.mapper;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 看板聚合 SQL 的静态校验(不需要数据库)。
 * <p>项目里没有 @SpringBootTest,Mapper XML 写错(方法名对不上、resultType 找不到、
 * foreach 参数名写错)原本要到启动时才炸。这里用 MyBatis 自己的解析器跑一遍,
 * 把"启动即失败"提前到单测。
 * <p>SQL 方言(CASE WHEN / DATE_FORMAT / ONLY_FULL_GROUP_BY)仍需在真实 MySQL 上验一次。
 */
class AdminStatsMapperXmlTest {

    private static final String NS = "com.kangjian.cloud.admin.mapper.AdminStatsMapper";
    private static Configuration cfg;

    @BeforeAll
    static void parseMapperXml() throws Exception {
        cfg = new Configuration();
        cfg.setMapUnderscoreToCamelCase(true);
        Path xml = Path.of("src/main/resources/mapper/AdminStatsMapper.xml");
        try (InputStream in = Files.newInputStream(xml)) {
            new XMLMapperBuilder(in, cfg, xml.toString(), cfg.getSqlFragments()).parse();
        }
    }

    @Test
    void allStatementsRegistered() {
        assertThat(cfg.hasStatement(NS + ".countAndPaidAmount")).isTrue();
        assertThat(cfg.hasStatement(NS + ".sumPaidSummary")).isTrue();
        assertThat(cfg.hasStatement(NS + ".countOrderByDay")).isTrue();
        assertThat(cfg.hasStatement(NS + ".sumAmountByMonth")).isTrue();
        assertThat(cfg.hasStatement(NS + ".selectPackageRank")).isTrue();
        assertThat(cfg.hasStatement(NS + ".selectStoreRank")).isTrue();
    }

    @Test
    void everyStatSqlCarriesLogicDelete() {
        // 手写 SQL 不走 MP 的 @TableLogic 自动拼接,漏写 deleted = 0 会把已删数据算进营收
        for (String id : List.of("countAndPaidAmount", "sumPaidSummary", "countOrderByDay",
                "sumAmountByMonth", "selectPackageRank", "selectStoreRank")) {
            BoundSql bs = boundSql(id, params());
            assertThat(normalize(bs.getSql()))
                    .as("%s 缺少 deleted = 0", id)
                    .containsIgnoringCase("deleted = 0");
        }
    }

    @Test
    void revenueStatusListExpanded() {
        BoundSql bs = boundSql("countAndPaidAmount", params());
        String sql = normalize(bs.getSql());
        // 3 个状态 + from + to = 5 个占位符。
        // 不写死 "IN (?,?,?)":MyBatis 展开 foreach 时占位符之间会留空白,那是它自己的行为,
        // 这里只关心"状态列表被展开成 3 个参数",不关心空格。
        assertThat(sql).containsPattern("status IN \\(\\s*\\?\\s*,\\s*\\?\\s*,\\s*\\?\\s*\\)");
        assertThat(bs.getParameterMappings()).hasSize(5);
        assertThat(sql).contains("create_time >= ?").contains("create_time < ?");
    }

    @Test
    void packageRankSortedAndLimitedInSql() {
        String sql = sql("selectPackageRank", params());
        assertThat(sql).contains("GROUP BY i.package_name")
                .contains("ORDER BY amt DESC")
                .contains("LIMIT ?");
        // 必须 join 订单表限制到已支付,否则未支付/已取消的明细也会进销量榜
        assertThat(sql).contains("JOIN oms_order o ON o.id = i.order_id");
    }

    @Test
    void dailyTrendCoversWholeRangeInOneQuery() {
        String sql = sql("countOrderByDay", params());
        assertThat(sql).contains("GROUP BY label")
                .contains("create_time >= ?").contains("create_time < ?");
        // 用 MIN(create_time) 排序,避免跨年时 label 字符串序错乱
        assertThat(sql).contains("ORDER BY MIN(create_time)");
    }

    /* ---------- 内部 ---------- */

    private static Map<String, Object> params() {
        Map<String, Object> p = new HashMap<>();
        p.put("from", LocalDateTime.now().minusDays(6));
        p.put("to", LocalDateTime.now());
        p.put("statuses", List.of(1, 2, 3));
        p.put("limit", 8);
        return p;
    }

    private static BoundSql boundSql(String name, Map<String, Object> params) {
        MappedStatement ms = cfg.getMappedStatement(NS + "." + name);
        return ms.getBoundSql(params);
    }

    /** 取已展开动态标签的 SQL(占位符保留),空白压平便于断言 */
    private static String sql(String name, Map<String, Object> params) {
        return normalize(boundSql(name, params).getSql());
    }

    private static String normalize(String sql) {
        return sql.replaceAll("\\s+", " ").trim();
    }
}
