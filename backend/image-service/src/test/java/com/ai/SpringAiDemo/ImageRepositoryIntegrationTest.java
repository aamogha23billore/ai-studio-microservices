package com.ai.SpringAiDemo;

import java.util.UUID;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

// Explicit opt-in; tests run against a newly generated, disposable schema only.
class ImageRepositoryIntegrationTest {
    static DriverManagerDataSource schemaOwner;
    static JdbcTemplate jdbc;
    static TransactionTemplate tx;
    static String schema;
    static boolean schemaCreated;
    ImageJobRepository jobs;
    ImageHistoryRepository history;

    @BeforeAll static void setup() {
        Assumptions.assumeTrue("true".equals(System.getenv("AI_IMAGE_INTEGRATION_TEST")), "Run scripts/local/verify-security.ps1 to enable");
        String password=System.getenv("IMAGE_TEST_DB_PASSWORD");
        assertNotNull(password,"Missing test database password");
        schemaOwner=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:5433/ai_image","ai_image",password);
        schema="ai_test_"+UUID.randomUUID().toString().replace("-","");
        new JdbcTemplate(schemaOwner).execute("CREATE SCHEMA "+schema);
        schemaCreated=true;
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:5433/ai_image?currentSchema="+schema,"ai_image",password);
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(ds);
        jdbc=new JdbcTemplate(ds);
        tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
    }

    @AfterAll static void cleanup() {
        if (schemaCreated) new JdbcTemplate(schemaOwner).execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");
    }
    @BeforeEach void reset() {
        assertEquals(schema,jdbc.queryForObject("SELECT current_schema()",String.class));
        jdbc.execute("TRUNCATE "+schema+".image_job_outbox,"+schema+".image_jobs,"+schema+".generated_images");
        jobs=new ImageJobRepository(jdbc);
        history=new ImageHistoryRepository(jdbc);
    }
    private UUID create(String owner) {
        return tx.execute(s->jobs.create(owner,"integration test prompt")).id();
    }
    private ImageJobService.Status retry(String owner,UUID id) {
        return tx.execute(s->jobs.retry(owner,id));
    }
    private void expectStatus(int status,org.junit.jupiter.api.function.Executable call) {
        assertEquals(status,assertThrows(ResponseStatusException.class,call).getStatusCode().value());
    }

    @Test void jobOwnershipAndActiveRecovery() {
        UUID id=create("alice");
        assertEquals(id,jobs.active("alice").getFirst().id());
        assertTrue(jobs.active("bob").isEmpty());
        assertEquals(id,jobs.status("alice",id).id());
        expectStatus(404,()->jobs.status("bob",id));
        expectStatus(429,()->create("bob"));
    }
    @Test void galleryOwnership() {
        byte[] png={(byte)137,80,78,71,13,10,26,10};
        UUID id=history.save("alice","test",png);
        assertEquals(id,history.list("alice",0).getFirst().id());
        assertTrue(history.list("bob",0).isEmpty());
        assertNull(history.read("bob",id));
        assertFalse(history.delete("bob",id));
        assertArrayEquals(png,history.read("alice",id));
        assertTrue(history.delete("alice",id));
    }
    @Test void retryOwnershipAndIdempotency() {
        UUID original=create("alice");
        jobs.fail(original,"test failure");
        assertTrue(jobs.retryable("bob").isEmpty());
        assertEquals(original,jobs.retryable("alice").getFirst().id());
        expectStatus(404,()->retry("bob",original));
        UUID child=retry("alice",original).id();
        assertEquals(child,retry("alice",original).id());
        assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM image_jobs WHERE retry_of=?",Long.class,original));
        assertEquals(2L,jdbc.queryForObject("SELECT count(*) FROM image_job_outbox",Long.class));
        assertTrue(jobs.retryable("alice").isEmpty());
    }
    @Test void boundedRetries() {
        UUID current=create("alice");
        for(int i=0;i<3;i++) {
            jobs.fail(current,"test failure");
            current=retry("alice",current).id();
        }
        jobs.fail(current,"test failure");
        UUID exhausted=current;
        expectStatus(409,()->retry("alice",exhausted));
        assertTrue(jobs.retryable("alice").isEmpty());
    }
    @Test void duplicateCompletion() {
        UUID id=create("alice");
        assertTrue(jobs.claim(id));
        byte[] png={(byte)137,80,78,71,13,10,26,10};
        assertEquals(Boolean.TRUE,tx.execute(s->jobs.complete(id,png)));
        assertEquals(Boolean.FALSE,tx.execute(s->jobs.complete(id,png)));
        assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM generated_images",Long.class));
    }
}
