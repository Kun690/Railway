import org.apache.kafka.storage.internals.log.OffsetIndex;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.FileSystemException;

/** Diagnostic only: uses this Kafka installation's API on a new temporary index, never broker data. */
public final class WindowsIndexRenameProbe {
    public static void main(String[] args) throws Exception {
        if (!System.getProperty("os.name").startsWith("Windows")) {
            throw new IllegalStateException("This diagnostic is specifically for Windows");
        }
        Path output = Paths.get("target", "kafka-diagnostics").toAbsolutePath().normalize();
        Files.createDirectories(output);
        Path directory = Files.createTempDirectory(output, "index-rename-");
        Path original = directory.resolve("00000000000000000000.index");
        Path renamed = directory.resolve("00000000000000000000.index.deleted");
        OffsetIndex index = null;
        boolean mappingBlocksRename = false;
        try {
            index = new OffsetIndex(original.toFile(), 0L, 1024, true);
            index.append(1L, 0);
            try {
                index.renameTo(renamed.toFile());
            } catch (FileSystemException expected) {
                mappingBlocksRename = true;
                System.out.println("RENAME_WITH_MAPPING_ERROR=" + expected.getClass().getSimpleName());
            }
            System.out.println("RENAME_WITH_MAPPING_BLOCKED=" + mappingBlocksRename);
            index.closeHandler();
            index = null;
            if (mappingBlocksRename) {
                Files.move(original, renamed);
                System.out.println("RENAME_AFTER_UNMAP_OK=" + Files.exists(renamed));
            }
            if (!mappingBlocksRename) throw new AssertionError("Current environment did not reproduce mapped-index rename failure");
            System.out.println("PROBE_REPRODUCED=true (diagnosis only, not a broker fix)");
        } finally {
            if (index != null) index.closeHandler();
            // Exact files created above only; no recursive delete and no access to D:/kafka-data.
            Files.deleteIfExists(original);
            Files.deleteIfExists(renamed);
            Files.delete(directory);
            System.out.println("TEMPORARY_PROBE_FILES_REMOVED=true");
        }
    }
}
