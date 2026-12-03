package com.ai.SpringAiDemo;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ImageMemoryAdmission {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ImageMemoryAdmission.class);
    private final boolean enabled;
    private final long minAvailable;
    private final long minCommit;
    public ImageMemoryAdmission(
            @Value("${AI_IMAGE_MEMORY_GUARD:false}") boolean enabled,
            @Value("${AI_IMAGE_MIN_AVAILABLE_MIB:4096}") long minAvailable,
            @Value("${AI_IMAGE_MIN_COMMIT_MIB:6144}") long minCommit) {
        if (minAvailable < 0 || minCommit < 0) throw new IllegalArgumentException("Negative memory threshold");
        this.enabled = enabled;
        this.minAvailable = minAvailable;
        this.minCommit = minCommit;
        log.info("Image memory guard enabled={}, available threshold={} MiB, commit threshold={} MiB", enabled,minAvailable,minCommit);
    }

    public boolean allowsNewInference() throws InterruptedException {
        if (!enabled) return true;
        Process process = null;
        try {
            process = new ProcessBuilder("powershell.exe","-NoProfile","-NonInteractive","-Command",
                "$ErrorActionPreference='Stop'; $m=Get-CimInstance Win32_PerfFormattedData_PerfOS_Memory; [Console]::WriteLine(('{0} {1}' -f $m.AvailableMBytes,[long][math]::Floor(($m.CommitLimit-$m.CommittedBytes)/1MB)))")
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(8,TimeUnit.SECONDS) || process.exitValue()!=0) {
                log.warn("Image memory probe unavailable; deferring inference");
                return false;
            }
            String[] values = new String(process.getInputStream().readNBytes(256),StandardCharsets.US_ASCII).trim().split("\\s+");
            if (values.length!=2) return false;
            long available=Long.parseLong(values[0]), commit=Long.parseLong(values[1]);
            boolean allowed=available>=minAvailable && commit>=minCommit;
            log.info("Image memory admission: available={} MiB, commit headroom={} MiB, allowed={}",available,commit,allowed);
            return allowed;
        } catch (java.io.IOException | NumberFormatException ex) {
            log.warn("Image memory probe failed; deferring inference ({})",ex.getClass().getSimpleName());
            return false;
        } finally {
            if (process!=null && process.isAlive()) process.destroyForcibly();
        }
    }
}
