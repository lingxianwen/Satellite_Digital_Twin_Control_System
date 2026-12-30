package org.example.satellite.telemetry;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalTelemetryStoreTest {
    @TempDir Path directory;

    @Test
    void writesBatchesAndReadsPersistedSatelliteHistory() throws Exception {
        int batchSize = 256;
        int batchCount = 64;
        long start = 10_000;
        ObjectMapper json = new ObjectMapper();
        LocalTelemetryStore writer = new LocalTelemetryStore(json, directory.toString());
        long elapsed;
        try {
            writer.recordLocalOrbit();
            var seed = writer.read("LOCAL-01", 0, Long.MAX_VALUE, 1);
            String payload = json.writeValueAsString(seed.packets());
            var samples = new ArrayList<List<LocalTelemetryStore.Sample>>();
            for (int batch = 0; batch < batchCount; batch++) {
                var records = new ArrayList<LocalTelemetryStore.Sample>();
                for (int index = 0; index < batchSize; index++) {
                    long time = start + ((long) batch * batchSize + index) * 1000;
                    records.add(new LocalTelemetryStore.Sample("LOCAL-02", time, payload));
                }
                samples.add(records);
            }
            long began = System.nanoTime();
            for (var batch : samples) writer.writeBatch(batch);
            elapsed = System.nanoTime() - began;
        } finally {
            writer.close();
        }

        LocalTelemetryStore reader = new LocalTelemetryStore(json, directory.toString());
        try {
            long began = System.nanoTime();
            var recent = reader.read("LOCAL-02", start, start + (long) batchCount * batchSize * 1000, 120);
            long readTime = System.nanoTime() - began;
            assertEquals(120, recent.sampleCount());
            assertEquals(720, recent.packets().size());
            assertEquals(start + ((long) batchCount * batchSize - 1) * 1000, recent.cursor());
            assertTrue(reader.read("LOCAL-02", recent.cursor(), recent.cursor() + 1000, 120).packets().isEmpty());
            double seconds = elapsed / 1_000_000_000.0;
            System.out.printf("Telemetry store: %,d committed records in %.2f s (%,.0f records/s), indexed read of 120 records %.2f ms%n",
                    batchCount * batchSize, seconds, batchCount * batchSize / seconds, readTime / 1_000_000.0);
        } finally {
            reader.close();
        }
    }
}

