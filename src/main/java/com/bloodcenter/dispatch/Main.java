package com.bloodcenter.dispatch;

import com.bloodcenter.dispatch.report.ReportRenderer;
import com.bloodcenter.dispatch.sample.SampleData;
import com.bloodcenter.dispatch.service.AllocationResult;
import com.bloodcenter.dispatch.service.BloodAllocationService;
import com.bloodcenter.dispatch.web.AllocationHttpServer;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.concurrent.CountDownLatch;

/**
 * 发血分配服务命令行入口，支持两种模式：
 *
 * <pre>
 *   ./run-demo.sh                 # 控制台演示：编译并打印样例分配报告（默认模式）
 *   java ... com.bloodcenter.dispatch.Main [yyyy-MM-dd]
 *   ./run-server.sh [port]        # HTTP 服务模式（默认 8080，仅监听 127.0.0.1）
 *   java ... com.bloodcenter.dispatch.Main serve [port]
 * </pre>
 *
 * <p>业务逻辑全部在 model/compat/policy/service 包中，CLI 与 HTTP 只是两种装配方式，
 * 也可直接在 Spring/定时任务中注入 {@link BloodAllocationService}。</p>
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && "serve".equalsIgnoreCase(args[0])) {
            int port = 8080;
            if (args.length > 1) {
                port = Integer.parseInt(args[1]);
            } else if (System.getenv("PORT") != null && !System.getenv("PORT").isBlank()) {
                port = Integer.parseInt(System.getenv("PORT"));
            }
            startHttp(port);
            return;
        }

        LocalDate today = SampleData.TODAY;
        if (args.length > 0) {
            try {
                today = LocalDate.parse(args[0]);
            } catch (DateTimeParseException e) {
                System.err.println("日期参数格式应为 yyyy-MM-dd，收到: " + args[0]);
                System.exit(2);
            }
        }

        SampleData.DailyBatch batch = SampleData.build();
        // 默认演示始终使用样例固定日 SampleData.TODAY 以保证可复现；显式传日期时用传入日期
        LocalDate allocationDate = args.length > 0 ? today : batch.date();

        BloodAllocationService service = new BloodAllocationService();
        AllocationResult result = service.allocate(
                allocationDate, batch.inventory(), batch.requests());

        System.out.print(ReportRenderer.render(result));

        // 有缺口时提示调度方“本日存在未满足申请”，便于接入监控/告警
        if (result.totalUnmet() > 0) {
            System.out.println("提示: 本日有 " + result.totalUnmet()
                    + " 袋申请未满足，报告第三节已给出原因，建议启动跨院调剂/紧急招募。");
        }
    }

    private static void startHttp(int port) throws Exception {
        AllocationHttpServer server = AllocationHttpServer.start(port);
        System.out.println("市中心血站发血分配服务已启动:");
        System.out.println("  http://127.0.0.1:" + server.port() + "/health");
        System.out.println("  http://127.0.0.1:" + server.port() + "/api/allocation");
        System.out.println("按 Ctrl+C 停止。");

        CountDownLatch stopped = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop();
            stopped.countDown();
        }));
        stopped.await();
    }
}
