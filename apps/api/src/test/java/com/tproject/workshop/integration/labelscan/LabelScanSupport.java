package com.tproject.workshop.integration.labelscan;

import static io.restassured.RestAssured.given;

import com.tproject.workshop.labelscan.extractor.FakeLabelExtractor;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;

/** Fake label images (real magic bytes + fixture marker) and helpers of the label scan ITs. */
final class LabelScanSupport {

    static final String PATH = "/v1/label-scans";

    private LabelScanSupport() {}

    static byte[] webp(String fixture) {
        return withMarker(
                new byte[] {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '},
                fixture);
    }

    static byte[] jpeg(String fixture) {
        return withMarker(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}, fixture);
    }

    static byte[] png() {
        return new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 0};
    }

    private static byte[] withMarker(byte[] header, String fixture) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(header);
        out.writeBytes((FakeLabelExtractor.MARKER + fixture).getBytes(StandardCharsets.US_ASCII));
        return out.toByteArray();
    }

    static ValidatableResponse scan(RequestSpecification spec, Object customerId, byte[] image) {
        RequestSpecification request = given().spec(spec).contentType("multipart/form-data");
        if (customerId != null) {
            request.multiPart("customerId", customerId.toString());
        }
        if (image != null) {
            request.multiPart("image", "label.bin", image, "image/webp");
        }
        return request.post(PATH).then();
    }

    static String scanId(RequestSpecification spec, int customerId, String fixture) {
        return scan(spec, customerId, webp(fixture)).statusCode(201).extract().path("scanId");
    }

    static ValidatableResponse sample(RequestSpecification spec, String scanId, byte[] image) {
        RequestSpecification request = given().spec(spec).contentType("multipart/form-data");
        if (image != null) {
            request.multiPart("image", "label.bin", image, "image/webp");
        }
        return request.put(PATH + "/" + scanId + "/sample").then();
    }

    static int device(
            JdbcTemplate jdbc,
            int customerId,
            int brandModelTypeId,
            String serial,
            String voltage) {
        return jdbc.queryForObject(
                """
                INSERT INTO customer_devices (id_customer, id_brand_model_type, color_ids,
                    serial_number, voltage)
                VALUES (?, ?, '{}'::int[], ?, ?) RETURNING id
                """,
                Integer.class,
                customerId,
                brandModelTypeId,
                serial,
                voltage);
    }
}
