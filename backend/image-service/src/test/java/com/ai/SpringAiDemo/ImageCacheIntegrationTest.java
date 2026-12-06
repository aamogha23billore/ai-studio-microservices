package com.ai.SpringAiDemo;

import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

class ImageCacheIntegrationTest {
    static DriverManagerDataSource admin;
    static String schema;
    static boolean created;
    static LettuceConnectionFactory factory;
    static StringRedisTemplate redis;
    static ImageHistoryRepository history;
    static final byte[] PNG={(byte)137,80,78,71,13,10,26,10};
    String owner;
    UUID id;
    String key;
    SimpleMeterRegistry metrics;
    ImagePayloadCache cache;

    @BeforeAll static void setup() {
        Assumptions.assumeTrue("true".equals(System.getenv("AI_CACHE_INTEGRATION_TEST")));
        String password=System.getenv("IMAGE_TEST_DB_PASSWORD");
        assertNotNull(password);
        admin=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:5433/ai_image","ai_image",password);
        schema="ai_cache_test_"+UUID.randomUUID().toString().replace("-","");
        new JdbcTemplate(admin).execute("CREATE SCHEMA "+schema);
        created=true;
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:5433/ai_image?currentSchema="+schema,"ai_image",password);
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(ds);
        history=new ImageHistoryRepository(new JdbcTemplate(ds));
        factory=new LettuceConnectionFactory(new RedisStandaloneConfiguration("127.0.0.1",6381));
        factory.afterPropertiesSet();
        redis=new StringRedisTemplate(factory);
        redis.afterPropertiesSet();
        assertEquals("PONG",redis.execute((org.springframework.data.redis.core.RedisCallback<String>) c->c.ping()));
    }
    @BeforeEach void fixture() {
        owner="cache-test-"+UUID.randomUUID();
        id=history.save(owner,"test",PNG);
        key="ai-studio:png:v1:"+Base64.getUrlEncoder().withoutPadding().encodeToString(owner.getBytes(StandardCharsets.UTF_8))+":"+id;
        metrics=new SimpleMeterRegistry();
        cache=new ImagePayloadCache(history,redis,true,metrics);
    }
    @AfterEach void cleanFixture() {
        try { if(key!=null) redis.delete(key); } finally { if(metrics!=null) metrics.close(); }
    }
    @AfterAll static void cleanup() {
        try { if(factory!=null) factory.destroy(); }
        finally { if(created) new JdbcTemplate(admin).execute("DROP SCHEMA "+schema+" CASCADE"); }
    }
    double count(String outcome) {
        var counter=metrics.find("ai.image.cache.events").tag("outcome",outcome).counter();
        return counter==null?0:counter.count();
    }
    @Test void missThenHit() {
        assertFalse(Boolean.TRUE.equals(redis.hasKey(key)));
        assertArrayEquals(PNG,cache.read(owner,id));
        assertEquals(1,count("miss"));
        assertArrayEquals(PNG,cache.read(owner,id));
        assertEquals(1,count("hit"));
    }
    @Test void ttlAndExpiry() throws Exception {
        cache.read(owner,id);
        Long ttl=redis.getExpire(key);
        assertNotNull(ttl);
        assertTrue(ttl>=290 && ttl<=300);
        // Accelerate this test key only, not the production TTL configuration.
        assertTrue(Boolean.TRUE.equals(redis.expire(key,Duration.ofMillis(100))));
        long deadline=System.nanoTime()+Duration.ofSeconds(5).toNanos();
        while(Boolean.TRUE.equals(redis.hasKey(key)) && System.nanoTime()<deadline) Thread.sleep(50);
        assertFalse(Boolean.TRUE.equals(redis.hasKey(key)));
        assertArrayEquals(PNG,cache.read(owner,id));
        assertEquals(2,count("miss"));
    }
    @Test void deleteEvicts() {
        cache.read(owner,id);
        assertTrue(cache.delete(owner,id));
        assertFalse(Boolean.TRUE.equals(redis.hasKey(key)));
        assertNull(history.read(owner,id));
        assertNull(cache.read(owner,id));
    }
    @Test void ownershipAndStaleCache() {
        cache.read(owner,id);
        assertNull(cache.read("other-"+owner,id));
        assertFalse(cache.delete("other-"+owner,id));
        assertTrue(history.delete(owner,id));
        assertTrue(Boolean.TRUE.equals(redis.hasKey(key)));
        assertNull(cache.read(owner,id));
    }
    @Test void corruptValueFallsBack() {
        redis.opsForValue().set(key,"not-valid-base64!",Duration.ofMinutes(1));
        assertArrayEquals(PNG,cache.read(owner,id));
        assertEquals(1,count("read_error"));
        assertEquals(Base64.getEncoder().encodeToString(PNG),redis.opsForValue().get(key));
    }
    @Test void connectionFailureFallsBack() {
        var unavailable=org.mockito.Mockito.mock(StringRedisTemplate.class);
        org.mockito.Mockito.when(unavailable.opsForValue()).thenThrow(new org.springframework.data.redis.RedisConnectionFailureException("simulated unavailable cache"));
        var fallback=new ImagePayloadCache(history,unavailable,true,metrics);
        assertArrayEquals(PNG,fallback.read(owner,id));
        assertEquals(1,count("read_error"));
        assertEquals(1,count("write_error"));
    }
    @Test void disabledCacheReadsDatabase() {
        var disabled=new ImagePayloadCache(history,redis,false,metrics);
        assertArrayEquals(PNG,disabled.read(owner,id));
        assertEquals(1,count("disabled"));
        assertFalse(Boolean.TRUE.equals(redis.hasKey(key)));
    }
}
