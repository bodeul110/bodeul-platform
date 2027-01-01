package com.example.bodeul.data.guide;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.bodeul.domain.model.GuideStep;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;

public class HospitalRouteVideoSourceTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void corruptedOrTruncatedCopyIsNotAcceptedEvenWhenFileHasSameSize() throws IOException {
        var file = temp.newFile("sample.mp4");
        var entry = new ZipEntry("sample.mp4");
        byte[] original = {1, 2, 3};
        var checksum = new CRC32();
        checksum.update(original);
        entry.setCrc(checksum.getValue());
        entry.setSize(original.length);
        Files.write(file.toPath(), original);
        assertTrue(HospitalRouteVideoSource.matches(file, entry));
        Files.write(file.toPath(), new byte[]{1, 2, 4});
        assertFalse(HospitalRouteVideoSource.matches(file, entry));
        Files.write(file.toPath(), new byte[]{1, 2});
        assertFalse(HospitalRouteVideoSource.matches(file, entry));
    }

    @Test public void localFilesNeverSubstituteForAnAssignedOrIncompleteReference() {
        assertTrue(HospitalRouteVideoSource.isUnbound(new GuideStep("HOSPITAL_ROUTE", 2, "", "")));
        for (int fields = 1; fields <= 7; fields++) {
            GuideStep step = new GuideStep("HOSPITAL_ROUTE", 2, "", "",
                    (fields & 1) == 0 ? "" : "route", (fields & 2) == 0 ? "" : "v1",
                    (fields & 4) == 0 ? "" : "안내 데스크를 지나세요.");
            assertFalse(HospitalRouteVideoSource.isUnbound(step));
        }
    }
}
