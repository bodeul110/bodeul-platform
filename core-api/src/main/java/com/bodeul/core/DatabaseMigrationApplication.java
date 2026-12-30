package com.bodeul.core;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

public final class DatabaseMigrationApplication {

    private DatabaseMigrationApplication() {
    }

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(BodeulCoreApiApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setAdditionalProfiles("migration");

        try (ConfigurableApplicationContext context = application.run(args)) {
            if ("preview".equals(System.getenv("MIGRATION_TARGET"))
                    && "true".equals(System.getenv("ENABLE_PATIENT_LOCATION"))) {
                verifyPatientLocation(context.getBean(JdbcTemplate.class));
                System.out.println("개발 V35 위치 동의 설정과 Core 실행 권한을 확인했습니다.");
            }
        }
    }

    static void verifyPatientLocation(JdbcTemplate jdbc) {
        // 실제 공유를 시작하거나 좌표를 조회하지 않고, 활성화와 실행 권한만 확인한다.
        try {
            Boolean ready = jdbc.queryForObject("""
                    select exists (
                        select 1 from bodeul.flyway_schema_history where version = '35' and success
                    ) and exists (
                        select 1 from bodeul.guardian_sharing_consent_settings
                        where singleton and location_sharing_enabled
                    ) and (
                        select bool_and(has_schema_privilege(role_name, 'bodeul', 'usage')
                            and has_function_privilege(role_name,
                              'bodeul.patient_location_preview(text,uuid,uuid,uuid,double precision,double precision,timestamptz)',
                              'execute')
                            and has_function_privilege(role_name, 'bodeul.expire_patient_location_shares()', 'execute')
                            and not has_table_privilege(role_name, 'bodeul.patient_location_shares',
                              'select,insert,update,delete'))
                        from (values ('bodeul_core_runtime'), ('bodeul_core_service')) roles(role_name)
                    )
                    """, Boolean.class);
            if (!Boolean.TRUE.equals(ready)) {
                throw new IllegalStateException("개발 V35 위치 동의 설정과 Core 실행 권한을 확인해 주세요.");
            }
        } catch (DataAccessException exception) {
            throw new IllegalStateException("개발 V35 위치 공유 DB 계약을 검증할 수 없습니다.");
        }
    }
}
