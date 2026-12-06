package com.bloodcenter.dispatch.report;

import com.bloodcenter.dispatch.model.BloodBag;
import com.bloodcenter.dispatch.model.BloodRequest;
import com.bloodcenter.dispatch.service.AllocationResult;
import com.bloodcenter.dispatch.service.AllocationResult.Assignment;
import com.bloodcenter.dispatch.service.AllocationResult.Fulfillment;
import com.bloodcenter.dispatch.service.AllocationResult.SurplusBag;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把 {@link AllocationResult} 渲染成适合终端阅读的中文分配方案报告。
 * 表格按显示宽度（中文/全角字符算 2 列）对齐，不依赖任何第三方库。
 */
public final class ReportRenderer {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private ReportRenderer() {
    }

    public static String render(AllocationResult r) {
        StringBuilder sb = new StringBuilder(8192);
        sb.append("======================================================================\n");
        sb.append("           市中心血站 · 每日发血分配方案（Java 分配服务）\n");
        sb.append("======================================================================\n");
        sb.append("分配基准日: ").append(r.allocationDate().format(DATE))
          .append("    申请单: ").append(r.fulfillments().size()).append(" 条")
          .append("    申请总量: ").append(r.totalRequested()).append(" 袋")
          .append("    实际发出: ").append(r.totalAllocated()).append(" 袋")
          .append("    缺口: ").append(r.totalUnmet()).append(" 袋\n");
        sb.append("优先级口径: 急诊 > Rh阴性育龄/妊娠女性 > 其他Rh阴性 > 要求到位日 > 提交日 > 单号\n");
        sb.append("选袋口径: 同型优先 + 稀有度保护 + FEFO临期优先 + 辐照适配/惩罚 + 临期救援折扣\n");

        sb.append("\n一、申请优先级与满足总览（处理顺序即分配优先级）\n");
        sb.append(renderOverview(r));

        sb.append("\n二、逐袋分配明细（哪一袋发给谁，附评分与规则标签）\n");
        sb.append(renderAssignments(r));

        sb.append("\n三、未满足申请的缺口诊断\n");
        sb.append(renderDiagnosis(r));

        sb.append("\n四、分配后剩余临期血袋预警（FEFO 救援后仍未出库）\n");
        sb.append(renderSurplus(r));

        sb.append("\n五、分成分满足情况\n");
        sb.append(renderComponentSummary(r));

        sb.append("\n======================================================================\n");
        sb.append("规则要点: 红细胞按供者细胞抗原方向相容(O为红细胞万能供者);\n");
        sb.append("          血浆按供者抗体方向相容(AB为血浆万能供者), 两方向相反;\n");
        sb.append("          Rh阴性血优先保障Rh阴性患者/育龄女性/急诊, 育龄女性禁止Rh+兜底;\n");
        sb.append("          辐照红细胞效期缩短为辐照后14天; 血小板保存期5天; 全流程FEFO。\n");
        sb.append("======================================================================\n");
        return sb.toString();
    }

    // ------------------------------------------------------------------

    private static String renderOverview(AllocationResult r) {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"#", "申请号", "医院 · 科室", "成分", "患者", "急诊", "辐照",
                "申请", "已发", "缺口", "状态"});
        int rank = 0;
        for (Fulfillment f : r.fulfillments()) {
            rank++;
            BloodRequest req = f.request();
            rows.add(new String[]{
                    String.valueOf(rank),
                    req.requestId(),
                    req.hospital() + " · " + req.department(),
                    req.component().chineseName(),
                    req.patient().describe(),
                    req.emergency() ? "是" : "",
                    req.irradiatedRequired() ? "是" : "",
                    String.valueOf(req.quantityUnits()),
                    String.valueOf(f.allocated()),
                    String.valueOf(f.unmet()),
                    f.status().chinese()
            });
        }
        return renderTable(rows);
    }

    private static String renderAssignments(AllocationResult r) {
        Map<String, List<Assignment>> byRequest = new LinkedHashMap<>();
        for (Assignment a : r.assignments()) {
            byRequest.computeIfAbsent(a.requestId(), k -> new ArrayList<>()).add(a);
        }
        StringBuilder sb = new StringBuilder();
        int rank = 0;
        for (Fulfillment f : r.fulfillments()) {
            rank++;
            BloodRequest req = f.request();
            sb.append("----------------------------------------------------------------------\n");
            sb.append('[').append(rank).append("] ").append(req.requestId())
              .append("  ").append(req.hospital()).append(" · ").append(req.department())
              .append("  ").append(req.component().chineseName())
              .append(" ×").append(req.quantityUnits()).append('\n');
            sb.append("    患者: ").append(req.patient().describe())
              .append(req.emergency() ? "  [急诊]" : "")
              .append(req.irradiatedRequired() ? "  [要求辐照]" : "")
              .append('\n');
            sb.append("    临床: ").append(req.clinicalNote()).append('\n');
            sb.append("    结果: ").append(f.status().chinese())
              .append("（发出 ").append(f.allocated()).append('/')
              .append(req.quantityUnits()).append("）\n");
            List<Assignment> list = byRequest.getOrDefault(req.requestId(), List.of());
            if (list.isEmpty()) {
                sb.append("    发出: 无\n");
                continue;
            }
            sb.append("    发出袋:\n");
            for (Assignment a : list) {
                BloodBag b = a.bag();
                String expiry = r.allocationDate()
                        .plusDays(a.daysLeft())
                        .format(DATE);
                sb.append("      - ").append(padRight(b.bagId(), 18))
                  .append(padRight(b.typeLabel(), 14))
                  .append(" 效期 ").append(expiry)
                  .append("(剩").append(String.format("%2d", a.daysLeft())).append("天) ")
                  .append(padRight(a.matchLevel().chinese(), 16))
                  .append(" ").append(a.cost().compact());
                if (!a.tags().isEmpty()) {
                    sb.append("  {").append(String.join("；", a.tags())).append('}');
                }
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    private static String renderDiagnosis(AllocationResult r) {
        List<Fulfillment> bad = r.fulfillments().stream()
                .filter(f -> f.unmet() > 0)
                .toList();
        if (bad.isEmpty()) {
            return "    全部申请均已满足，无缺口。\n";
        }
        StringBuilder sb = new StringBuilder();
        for (Fulfillment f : bad) {
            sb.append("  * ").append(f.request().requestId())
              .append("（").append(f.request().hospital()).append(" · ")
              .append(f.request().department()).append("，缺口 ")
              .append(f.unmet()).append(" 袋）:\n");
            for (String reason : f.diagnosis()) {
                sb.append("      - ").append(reason).append('\n');
            }
        }
        return sb.toString();
    }

    private static String renderSurplus(AllocationResult r) {
        if (r.surplusBags().isEmpty()) {
            return "    无剩余临期袋。\n";
        }
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"血袋号", "成分/血型", "有效失效日", "剩余天数", "说明"});
        for (SurplusBag s : r.surplusBags()) {
            BloodBag b = s.bag();
            rows.add(new String[]{
                    b.bagId(),
                    b.typeLabel(),
                    r.allocationDate().plusDays(s.daysLeft()).format(DATE),
                    s.daysLeft() + " 天",
                    s.note()
            });
        }
        return renderTable(rows);
    }

    private static String renderComponentSummary(AllocationResult r) {
        // 以申请侧聚合需求，以分配明细聚合发出
        Map<String, int[]> agg = new LinkedHashMap<>(); // name -> [requested, allocated]
        for (Fulfillment f : r.fulfillments()) {
            String name = f.request().component().chineseName();
            int[] arr = agg.computeIfAbsent(name, k -> new int[2]);
            arr[0] += f.request().quantityUnits();
            arr[1] += f.allocated();
        }
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"成分", "申请袋数", "发出袋数", "满足率", "未满足"});
        for (Map.Entry<String, int[]> e : agg.entrySet()) {
            int req = e.getValue()[0];
            int alloc = e.getValue()[1];
            String rate = String.format("%.0f%%", 100.0 * alloc / req);
            rows.add(new String[]{e.getKey(), String.valueOf(req), String.valueOf(alloc),
                    rate, String.valueOf(req - alloc)});
        }
        return renderTable(rows);
    }

    // ------------------------------------------------------------------
    // 简易 CJK 感知表格
    // ------------------------------------------------------------------

    /** 渲染等宽表格：首行为表头，按各列最大显示宽度对齐。 */
    static String renderTable(List<String[]> rows) {
        int cols = rows.get(0).length;
        int[] widths = new int[cols];
        for (String[] row : rows) {
            for (int c = 0; c < cols; c++) {
                widths[c] = Math.max(widths[c], displayWidth(row[c]));
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rows.size(); i++) {
            String[] row = rows.get(i);
            sb.append("  | ");
            for (int c = 0; c < cols; c++) {
                sb.append(padRight(row[c], widths[c]));
                sb.append(" | ");
            }
            sb.append('\n');
            if (i == 0) {
                sb.append("  |");
                for (int c = 0; c < cols; c++) {
                    sb.append('-');
                    sb.append("-".repeat(widths[c] + 1));
                    sb.append("|");
                }
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    /** 字符串显示宽度：CJK/全角字符按 2 列，其余按 1 列。 */
    static int displayWidth(String s) {
        int width = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            width += isWideCodePoint(cp) ? 2 : 1;
            i += Character.charCount(cp);
        }
        return width;
    }

    /** 按显示宽度右侧补空格；若已超宽则原样返回（不截断，避免丢信息）。 */
    static String padRight(String s, int width) {
        int w = displayWidth(s);
        if (w >= width) {
            return s;
        }
        return s + " ".repeat(width - w);
    }

    private static boolean isWideCodePoint(int cp) {
        return (cp >= 0x1100 && cp <= 0x115F)   // Hangul Jamo
                || (cp >= 0x2E80 && cp <= 0x303E) // CJK 部首/康熙/标点
                || (cp >= 0x3041 && cp <= 0x33FF)  // 假名/CJK 符号
                || (cp >= 0x3400 && cp <= 0x4DBF)  // 扩展 A
                || (cp >= 0x4E00 && cp <= 0x9FFF)  // CJK 统一表意
                || (cp >= 0xA000 && cp <= 0xA4CF)  // 彝文
                || (cp >= 0xAC00 && cp <= 0xD7A3)  // Hangul 音节
                || (cp >= 0xF900 && cp <= 0xFAFF)  // 兼容表意
                || (cp >= 0xFE30 && cp <= 0xFE4F)  // CJK 兼容标点
                || (cp >= 0xFF00 && cp <= 0xFF60)  // 全角形式
                || (cp >= 0xFFE0 && cp <= 0xFFE6)   // 全角符号
                || (cp >= 0x20000 && cp <= 0x2FA1F); // 扩展 B+
    }
}
