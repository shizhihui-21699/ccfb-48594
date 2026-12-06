package com.bloodcenter.dispatch.web;

import com.bloodcenter.dispatch.sample.SampleData;
import com.bloodcenter.dispatch.service.AllocationResult;
import com.bloodcenter.dispatch.service.BloodAllocationService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/**
 * 零依赖 HTTP 适配层（JDK 内置 {@link HttpServer}），把分配服务暴露为网络接口：
 * <ul>
 *   <li>{@code GET /health} —— 健康检查；</li>
 *   <li>{@code GET /api/allocation} —— 对内置样例批次执行分配，返回完整方案 JSON；</li>
 *   <li>{@code GET /} —— 接口说明。</li>
 * </ul>
 *
 * <p>这是“服务化”的最小可运行形态：生产环境中把 {@link SampleData} 换成
 * 数据库/医院接口加载的 {@code inventory + requests}，并在 POST 端点做 JSON 反序列化
 * （或直接在 Spring Boot 中注入 {@link BloodAllocationService}）即可。</p>
 */
public final class AllocationHttpServer {

    private final HttpServer server;
    private final BloodAllocationService service;
    private final SampleData.DailyBatch batch;

    private AllocationHttpServer(HttpServer server) {
        this.server = server;
        this.service = new BloodAllocationService();
        this.batch = SampleData.build();
    }

    /** 在本机回环地址启动服务（默认端口由调用方指定）。 */
    public static AllocationHttpServer start(int port) throws IOException {
        HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        AllocationHttpServer app = new AllocationHttpServer(httpServer);

        httpServer.createContext("/health", app::handleHealth);
        httpServer.createContext("/api/allocation", app::handleAllocation);
        httpServer.createContext("/", app::handleIndex);
        httpServer.setExecutor(null); // 使用默认分发线程
        httpServer.start();
        return app;
    }

    public void stop() {
        server.stop(0);
    }

    public int port() {
        return server.getAddress().getPort();
    }

    private void handleHealth(HttpExchange ex) throws IOException {
        writeJson(ex, 200, "{\"status\":\"UP\",\"service\":\"blood-allocation-service\"}");
    }

    private void handleAllocation(HttpExchange ex) throws IOException {
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            writeJson(ex, 405, "{\"error\":\"method not allowed, use GET\"}");
            return;
        }
        AllocationResult result = service.allocate(batch.date(), batch.inventory(), batch.requests());
        writeJson(ex, 200, JsonAllocationWriter.toJson(result));
    }

    private void handleIndex(HttpExchange ex) throws IOException {
        String body = "Blood Allocation Service\n"
                + "  GET /health            健康检查\n"
                + "  GET /api/allocation   样例批次分配方案(JSON)\n";
        write(ex, 200, "text/plain; charset=utf-8", body);
    }

    private static void writeJson(HttpExchange ex, int status, String json) throws IOException {
        write(ex, status, "application/json; charset=utf-8", json);
    }

    private static void write(HttpExchange ex, int status, String contentType, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
