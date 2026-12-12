package com.klx.learninghub.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/** Ficheiros de teste: os extratos reais do pacote (em src/test/resources/data) e CSVs sintéticos para casos de borda. */
public final class Uploads {

    public static final String IFCAM_NAME = "20261118_Extract_IFCAM - Copia.csv";
    public static final String LINKEDIN_NAME = "LinkedIn_LearnerDetail_30Sep2026-31Oct2026.csv";
    public static final String PLURALSIGHT_NAME = "Pluralsight_CourseSummary_202610.csv";

    private Uploads() {
    }

    public static byte[] resource(String name) {
        try (InputStream in = Uploads.class.getResourceAsStream("/data/" + name)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static byte[] text(String csv) {
        return csv.getBytes(StandardCharsets.UTF_8);
    }

    public static MockMultipartHttpServletRequestBuilder upload(String provider, String fileName, byte[] bytes, String email, String role) {
        return (MockMultipartHttpServletRequestBuilder) multipart("/api/imports/" + provider)
                .file(new MockMultipartFile("file", fileName, "text/csv", bytes))
                .header("X-Session-Email", email).header("X-Session-Role", role);
    }
}
