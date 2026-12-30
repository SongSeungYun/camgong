package com.camgong.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class SchemaIT extends IntegrationTestBase {

    @Test
    void contextLoadsAndSchemaValidatesWithSeededMembers() {
        // ddl-auto=validate 를 통과해 컨텍스트가 떴고, 시드 회원 3명이 있다
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member", Integer.class)).isEqualTo(3);
    }

    @Test
    void schemaComesFromFlywayMigrationsNotFromSqlInit() {
        // 빈 DB 에 V1~V9 가 차례로 적용되었고(그 뒤 validate 통과), 기동 때마다 다시 도는 schema.sql 은 더 없다
        assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success = 1 ORDER BY installed_rank", String.class))
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9");
        assertThat(new ClassPathResource("schema.sql").exists()).isFalse();
    }

    @Test
    void schoolCannotBeEmpty() {
        // V2 의 CHECK: 행이 있는 DB 에 V2 를 적용하면 '' 로 채워지는 대신 실패하게 하는 장치이기도 하다
        assertThatThrownBy(() -> jdbc.update("UPDATE member SET school = '' WHERE id = 1"))
                .hasMessageContaining("chk_member_school");
        long id = com.camgong.support.GroupBuySeed.groupBuy().insert(jdbc);
        assertThatThrownBy(() -> jdbc.update("UPDATE group_buy SET school = '' WHERE id = ?", id))
                .hasMessageContaining("chk_group_buy_school");
    }
}
