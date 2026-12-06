package com.bloodcenter.dispatch.web;

import com.bloodcenter.dispatch.model.BloodBag;
import com.bloodcenter.dispatch.model.BloodRequest;
import com.bloodcenter.dispatch.service.AllocationResult;
import com.bloodcenter.dispatch.service.AllocationResult.Assignment;
import com.bloodcenter.dispatch.service.AllocationResult.CostBreakdown;
import com.bloodcenter.dispatch.service.AllocationResult.Fulfillment;
import com.bloodcenter.dispatch.service.AllocationResult.SurplusBag;

/**
 * {@link AllocationResult} 的最小 JSON 序列化器（零依赖，仅输出）。
 * 供 HTTP 接口返回分配方案；生产环境接入 Spring/Jackson 时可直接替换为对象映射。
 */
public final class JsonAllocationWriter {

    private JsonAllocationWriter() {
    }

    public static String toJson(AllocationResult r) {
        StringBuilder sb = new StringBuilder(16 * 1024);
        sb.append('{');
        sb.append("\"allocationDate\":\"").append(r.allocationDate()).append("\",");
        sb.append("\"totalRequested\":").append(r.totalRequested()).append(',');
        sb.append("\"totalAllocated\":").append(r.totalAllocated()).append(',');
        sb.append("\"totalUnmet\":").append(r.totalUnmet()).append(',');

        sb.append("\"fulfillments\":[");
        for (int i = 0; i < r.fulfillments().size(); i++) {
            Fulfillment f = r.fulfillments().get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append(fulfillmentJson(i + 1, f));
        }
        sb.append("],");

        sb.append("\"assignments\":[");
        for (int i = 0; i < r.assignments().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(assignmentJson(r.assignments().get(i)));
        }
        sb.append("],");

        sb.append("\"surplusBags\":[");
        for (int i = 0; i < r.surplusBags().size(); i++) {
            SurplusBag s = r.surplusBags().get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append('{');
            sb.append("\"bag\":").append(bagJson(s.bag()));
            sb.append(",\"effectiveExpiry\":\"")
              .append(r.allocationDate().plusDays(s.daysLeft()))
              .append('"');
            sb.append(",\"daysLeft\":").append(s.daysLeft());
            sb.append(",\"note\":").append(quote(s.note()));
            sb.append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String fulfillmentJson(int rank, Fulfillment f) {
        BloodRequest req = f.request();
        StringBuilder sb = new StringBuilder();
        sb.append('{');
        sb.append("\"rank\":").append(rank).append(',');
        sb.append("\"requestId\":").append(quote(req.requestId())).append(',');
        sb.append("\"hospital\":").append(quote(req.hospital())).append(',');
        sb.append("\"department\":").append(quote(req.department())).append(',');
        sb.append("\"component\":\"").append(req.component().name()).append("\",");
        sb.append("\"componentName\":").append(quote(req.component().chineseName())).append(',');
        sb.append("\"quantity\":").append(req.quantityUnits()).append(',');
        sb.append("\"allocated\":").append(f.allocated()).append(',');
        sb.append("\"unmet\":").append(f.unmet()).append(',');
        sb.append("\"status\":\"").append(f.status().name()).append("\",");
        sb.append("\"statusName\":").append(quote(f.status().chinese())).append(',');
        sb.append("\"emergency\":").append(req.emergency()).append(',');
        sb.append("\"irradiatedRequired\":").append(req.irradiatedRequired()).append(',');
        sb.append("\"clinicalNote\":").append(quote(req.clinicalNote())).append(',');
        sb.append("\"patient\":{");
        sb.append("\"bloodType\":\"").append(req.patient().bloodType().display()).append("\",");
        sb.append("\"sex\":\"").append(req.patient().sex().name()).append("\",");
        sb.append("\"age\":").append(req.patient().age()).append(',');
        sb.append("\"pregnant\":").append(req.patient().pregnant()).append(',');
        sb.append("\"childbearingProtected\":").append(req.patient().rhProtectedFemale()).append(',');
        sb.append("\"description\":").append(quote(req.patient().describe()));
        sb.append("},");
        sb.append("\"diagnosis\":[");
        for (int i = 0; i < f.diagnosis().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(quote(f.diagnosis().get(i)));
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String assignmentJson(Assignment a) {
        StringBuilder sb = new StringBuilder();
        sb.append('{');
        sb.append("\"requestId\":").append(quote(a.requestId())).append(',');
        sb.append("\"hospital\":").append(quote(a.hospital())).append(',');
        sb.append("\"department\":").append(quote(a.department())).append(',');
        sb.append("\"bag\":").append(bagJson(a.bag())).append(',');
        sb.append("\"matchLevel\":\"").append(a.matchLevel().name()).append("\",");
        sb.append("\"matchLevelName\":").append(quote(a.matchLevel().chinese())).append(',');
        sb.append("\"daysLeft\":").append(a.daysLeft()).append(',');
        CostBreakdown c = a.cost();
        sb.append("\"cost\":{");
        sb.append("\"match\":").append(c.matchCost()).append(',');
        sb.append("\"rarity\":").append(c.rarityCost()).append(',');
        sb.append("\"expiry\":").append(c.expiryCost()).append(',');
        sb.append("\"irradiation\":").append(c.irradiationCost()).append(',');
        sb.append("\"rescueDiscount\":").append(c.rescueDiscount()).append(',');
        sb.append("\"total\":").append(c.total());
        sb.append("},");
        sb.append("\"tags\":[");
        for (int i = 0; i < a.tags().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(quote(a.tags().get(i)));
        }
        sb.append("]}");
        return sb.toString();
    }

    /** 血袋基础 JSON（实际有效失效日由调用方按 daysLeft/策略补充）。 */
    private static String bagJson(BloodBag b) {
        StringBuilder sb = new StringBuilder();
        sb.append('{');
        sb.append("\"bagId\":").append(quote(b.bagId())).append(',');
        sb.append("\"component\":\"").append(b.component().name()).append("\",");
        sb.append("\"bloodType\":\"").append(b.bloodType().display()).append("\",");
        sb.append("\"collectedOn\":\"").append(b.collectedOn()).append("\",");
        sb.append("\"expiresOn\":\"").append(b.expiresOn()).append("\",");
        sb.append("\"irradiated\":").append(b.irradiated()).append(',');
        sb.append("\"irradiatedOn\":")
          .append(b.irradiatedOn() == null ? "null" : quote(b.irradiatedOn().toString()));
        sb.append('}');
        return sb.toString();
    }

    /** JSON 字符串转义（含引号、反斜杠、控制字符）。 */
    public static String quote(String s) {
        if (s == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(s.length() + 8);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (ch < 0x20) {
                        sb.append(String.format("\\u%04x", (int) ch));
                    } else {
                        sb.append(ch);
                    }
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }
}
