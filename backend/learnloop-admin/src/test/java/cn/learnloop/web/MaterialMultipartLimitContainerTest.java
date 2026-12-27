package cn.learnloop.web;

import cn.learnloop.framework.handler.GlobalExceptionHandler;
import jakarta.servlet.MultipartConfigElement;
import org.apache.catalina.Context;
import org.apache.catalina.Wrapper;
import org.apache.catalina.startup.Tomcat;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.multipart.MultipartResolver;
import org.springframework.web.multipart.support.StandardServletMultipartResolver;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 真实嵌入式 Tomcat 容器级 multipart 限额测试：验证 Spring Boot 4.1 / Tomcat 11 将容器超限异常
 * 包装为 {@code MaxUploadSizeExceededException} 后，资料接口仍映射为 300004 而非旧 2 MB 提示。
 */
class MaterialMultipartLimitContainerTest {

    private static final int MAX_FILE_BYTES = 1024;
    private static final int MAX_REQUEST_BYTES = 4096;

    private static Tomcat tomcat;
    private static Path baseDir;
    private static int port;
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final ObjectMapper JSON = new ObjectMapper();

    @BeforeAll
    static void startContainer() throws Exception {
        baseDir = Files.createTempDirectory("learnloop-material-tomcat-");
        tomcat = new Tomcat();
        tomcat.setBaseDir(baseDir.toString());
        tomcat.setPort(0);
        tomcat.getConnector();

        AnnotationConfigWebApplicationContext webContext = new AnnotationConfigWebApplicationContext();
        webContext.register(ContainerMvcConfig.class);

        Context context = tomcat.addContext("", baseDir.toAbsolutePath().toString());
        Wrapper wrapper = Tomcat.addServlet(context, "dispatcher", new DispatcherServlet(webContext));
        wrapper.setLoadOnStartup(1);
        wrapper.setMultipartConfigElement(new MultipartConfigElement(
                "", MAX_FILE_BYTES, MAX_REQUEST_BYTES, 0));
        context.addServletMappingDecoded("/", "dispatcher");

        tomcat.start();
        port = tomcat.getConnector().getLocalPort();
    }

    @AfterAll
    static void stopContainer() throws Exception {
        if (tomcat != null) {
            tomcat.stop();
            tomcat.destroy();
        }
        if (baseDir != null) {
            try (var paths = Files.walk(baseDir)) {
                paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                        // best-effort cleanup
                    }
                });
            }
        }
    }

    @Test
    void containerFileSizeLimitMapsToMaterialTooLargeError() throws Exception {
        assertTooLarge(sendMultipart(2048));
    }

    @Test
    void containerRequestSizeLimitMapsToMaterialTooLargeError() throws Exception {
        assertTooLarge(sendMultipart(MAX_REQUEST_BYTES + 1024));
    }

    private static HttpResponse<byte[]> sendMultipart(int fileBytes) throws Exception {
        String boundary = "----learnloop-container-limit";
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writeUtf8(body, "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"name\"\r\n\r\n"
                + "容器限额测试\r\n");
        writeUtf8(body, "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"limit.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n");
        body.write(new byte[fileBytes]);
        writeUtf8(body, "\r\n--" + boundary + "--\r\n");

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/courses/10/materials"))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
    }

    private static void assertTooLarge(HttpResponse<byte[]> response) {
        String body = new String(response.body(), StandardCharsets.UTF_8);
        assertEquals(200, response.statusCode(), body);
        JsonNode json = JSON.readTree(body);
        assertEquals(300004, json.get("code").asInt(), body);
        assertFalse(json.get("success").asBoolean(), body);
        assertFalse(json.get("msg").asText().contains("2 MB"), body);
    }

    private static void writeUtf8(ByteArrayOutputStream out, String text) {
        out.writeBytes(text.getBytes(StandardCharsets.UTF_8));
    }

    @Configuration
    @EnableWebMvc
    static class ContainerMvcConfig {

        @Bean
        GlobalExceptionHandler globalExceptionHandler() {
            return new GlobalExceptionHandler();
        }

        @Bean
        MultipartResolver multipartResolver() {
            return new StandardServletMultipartResolver();
        }
    }
}
