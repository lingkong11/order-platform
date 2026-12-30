package com.lion.orderplatform.common;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SnowflakeIdGeneratorTest {

    @Test
    void generatesUniqueMonotonicIds() {
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(1, 1);
        Set<Long> seen = new HashSet<>();
        long previous = -1L;

        for (int i = 0; i < 100_000; i++) {
            long id = generator.nextId();
            assertTrue(id > 0);
            assertTrue(id > previous, "ids must be monotonically increasing");
            assertTrue(seen.add(id), "duplicate id generated: " + id);
            previous = id;
        }
    }

    @Test
    void rejectsOutOfRangeWorkerAndDatacenterIds() {
        assertThrows(IllegalArgumentException.class, () -> new SnowflakeIdGenerator(32, 0));
        assertThrows(IllegalArgumentException.class, () -> new SnowflakeIdGenerator(0, 32));
        assertThrows(IllegalArgumentException.class, () -> new SnowflakeIdGenerator(-1, 0));
    }

    @Test
    void buildsPrefixedBusinessNumbers() {
        String orderNo = SnowflakeIdGenerator.no("O");
        String payNo = SnowflakeIdGenerator.no("P");

        assertTrue(orderNo.matches("O\\d+"));
        assertTrue(payNo.matches("P\\d+"));
        assertEquals('O', orderNo.charAt(0));
    }

    @Test
    void differentWorkersDoNotCollide() {
        SnowflakeIdGenerator workerA = new SnowflakeIdGenerator(1, 1);
        SnowflakeIdGenerator workerB = new SnowflakeIdGenerator(2, 1);

        Set<Long> ids = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            ids.add(workerA.nextId());
            ids.add(workerB.nextId());
        }
        assertEquals(20_000, ids.size());
    }
}
