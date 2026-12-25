package com.archives.service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.lionsoul.ip2region.xdb.Searcher;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 本地离线 IP 归属地解析服务（基于 lionsoul2014/ip2region）。
 * 启动时将 .xdb 加载到内存，微秒级查询，无任何外部网络调用。
 */
@Slf4j
@Service
public class IpRegionService {
    private Searcher searcher;

    @PostConstruct
    public void init() {
        try {
            ClassPathResource res = new ClassPathResource("ip2region/ip2region.xdb");
            if (!res.exists()) {
                log.warn("ip2region.xdb not found on classpath; IP region lookup disabled.");
                return;
            }
            try (InputStream is = res.getInputStream()) {
                byte[] buf = is.readAllBytes();
                this.searcher = Searcher.newWithBuffer(buf);
                log.info("Loaded offline ip2region.xdb ({} bytes) into memory.", buf.length);
            }
        } catch (Exception e) {
            log.warn("Failed to initialize ip2region searcher: {}", e.getMessage());
        }
    }

    @PreDestroy
    public void destroy() {
        if (this.searcher != null) {
            try {
                this.searcher.close();
            } catch (IOException ignored) {
            }
        }
    }

    public String resolve(String ip) {
        if (ip == null || ip.isBlank()) return "-";
        String trimmed = ip.trim();
        if (isPrivateOrLoopback(trimmed)) return "内网 / 本地";
        if (trimmed.contains(":")) return "IPv6";
        if (this.searcher == null) return "";
        try {
            String raw = this.searcher.search(trimmed);
            return formatRegion(raw);
        } catch (Exception e) {
            log.debug("IP lookup failed for {}: {}", trimmed, e.getMessage());
            return "";
        }
    }

    /** 将 "国家|区域|省份|城市|运营商" 格式化为简洁中文展示 */
    public static String formatRegion(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String[] parts = raw.split("\\|");
        String country = clean(parts, 0);
        String province = clean(parts, 2);
        String city = clean(parts, 3);
        String isp = clean(parts, 4);

        List<String> out = new ArrayList<>();
        if ("中国".equals(country)) {
            String pShort = stripSuffix(province);
            String cShort = stripSuffix(city);
            if (!pShort.isEmpty()) out.add(pShort);
            if (!cShort.isEmpty() && !cShort.equals(pShort)) out.add(cShort);
            if (!isp.isEmpty()) out.add(isp);
            return out.isEmpty() ? "中国" : String.join(" · ", out);
        }
        if (!country.isEmpty()) out.add(country);
        if (!province.isEmpty() && !province.equals(country)) out.add(province);
        if (!city.isEmpty() && !city.equals(province) && !city.equals(country)) out.add(city);
        return out.isEmpty() ? "未知" : String.join(" · ", out);
    }

    private static String clean(String[] parts, int idx) {
        if (idx >= parts.length || parts[idx] == null) return "";
        String v = parts[idx].trim();
        return ("0".equals(v) || v.equalsIgnoreCase("null")) ? "" : v;
    }

    private static String stripSuffix(String s) {
        if (s == null || s.isEmpty()) return "";
        return s.replaceAll("(省|市|壮族自治区|回族自治区|维吾尔自治区|自治区|特别行政区)$", "");
    }

    private static boolean isPrivateOrLoopback(String ip) {
        return ip.startsWith("127.")
                || ip.startsWith("10.")
                || ip.startsWith("192.168.")
                || ip.matches("^172\\.(1[6-9]|2\\d|3[01])\\..*")
                || "0:0:0:0:0:0:0:1".equals(ip)
                || "::1".equals(ip);
    }
}
