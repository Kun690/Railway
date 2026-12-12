package com.life.bank.palm.service.rail;

import com.life.bank.palm.service.snowflake.config.SnowflakeIdWorker;
import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class StockRequestNumberTest {
    @Test
    void twoWorkersKeepTheirOwnMachineBits() {
        SnowflakeIdWorker first = new SnowflakeIdWorker(3,1);
        SnowflakeIdWorker second = new SnowflakeIdWorker(5,1);
        assertEquals(3L, (first.nextId() >>> 12) & 63L);
        assertEquals(5L, (second.nextId() >>> 12) & 63L);
    }

    @Test
    void sequenceRollsIntoNextMillisecondAfter4096Ids() {
        long now = 1800000000000L;
        AtomicInteger reads = new AtomicInteger();
        SnowflakeIdWorker worker = new SnowflakeIdWorker(3,1) {
            @Override protected long timeGen() { return reads.incrementAndGet() > 4097 ? now + 1 : now; }
        };
        long first = worker.nextId();
        for (int i = 1; i < 4096; i++) assertEquals(first + i,worker.nextId());
        assertEquals(first + (1L << 22),worker.nextId());
    }

    @Test
    void clockRollbackRejectsCandidate() {
        AtomicLong time = new AtomicLong(1800000000000L);
        SnowflakeIdWorker worker = new SnowflakeIdWorker(3,1) {
            @Override protected long timeGen() { return time.get(); }
        };
        worker.nextId();
        time.decrementAndGet();
        assertThrows(RuntimeException.class,worker::nextId);
    }
}
