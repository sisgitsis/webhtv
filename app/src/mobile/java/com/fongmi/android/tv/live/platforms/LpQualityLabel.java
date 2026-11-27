package com.fongmi.android.tv.live.platforms;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Port of pure_live's LiveQualityLabel.normalize
 * (lib/core/utils/live_quality_label.dart), without its i18n display layer:
 * the normalizer's output vocabulary is already Chinese, which is what the
 * display layer resolves to for this app's locale.
 */
public final class LpQualityLabel {

    private LpQualityLabel() {
    }

    public static String normalize(String platform, String rawLabel, Object id, Long bitrate, String resolution) {
        String raw = rawLabel == null ? "" : rawLabel.trim().replaceAll("\\s+", " ");
        if (containsCjk(raw)) return raw;

        String token = token(raw.isEmpty() ? (id == null ? "" : id.toString()) : raw);
        String platformToken = platform == null ? "" : platform.trim().toLowerCase();
        String mapped;
        switch (platformToken) {
            case "bilibili":
                mapped = bilibili(token, id);
                break;
            case "douyin":
                mapped = douyin(token);
                break;
            default:
                mapped = generic(token);
                break;
        }
        if (mapped != null) return mapped;

        String resolutionLabel = resolutionLabel(resolution);
        if (resolutionLabel != null) return resolutionLabel;
        if (!raw.isEmpty()) return raw;
        if (bitrate != null && bitrate > 0) return bitrateLabel(bitrate);
        String idText = id == null ? "" : id.toString().trim();
        return idText.isEmpty() ? "默认" : "清晰度 " + idText;
    }

    public static String normalize(String platform, String rawLabel, Object id) {
        return normalize(platform, rawLabel, id, null, null);
    }

    public static String normalize(String platform, String rawLabel, Object id, Long bitrate) {
        return normalize(platform, rawLabel, id, bitrate, null);
    }

    private static String bilibili(String token, Object id) {
        Integer qn = null;
        try {
            qn = Integer.parseInt(id == null ? token : id.toString());
        } catch (Exception ignored) {
        }
        if (qn != null) {
            switch (qn) {
                case 30000: return "杜比";
                case 20000: return "4K";
                case 10000: return "原画";
                case 400: return "蓝光";
                case 250: return "超清";
                case 150: return "高清";
                case 80: return "流畅";
                default: break;
            }
        }
        return generic(token);
    }

    private static String douyin(String token) {
        switch (token) {
            case "origin": case "origion": case "original": case "source": return "原画";
            case "fullhd": case "fullhd1": case "uhd": case "uhd1": case "blue": case "bluray": case "blueray": return "蓝光";
            case "fhd": case "hd": case "hd1": return "超清";
            case "sd": case "sd2": return "高清";
            case "ld": case "sd1": return "标清";
            case "md": return "流畅";
            case "auto": return "自动";
            default: return generic(token);
        }
    }

    private static String generic(String token) {
        switch (token) {
            case "original": case "origin": case "origion": case "source": return "原画";
            case "blue": case "bluray": case "blueray": return "蓝光";
            case "uhd": case "super": case "superhd": case "fullhd": case "fhd": return "超清";
            case "hd": case "high": return "高清";
            case "sd": case "standard": case "medium": return "标清";
            case "low": case "ld": case "smooth": case "fluent": return "流畅";
            case "auto": return "自动";
            case "default": return "默认";
            default: return null;
        }
    }

    private static String token(String value) {
        return value.toLowerCase().replaceAll("[^a-z0-9]+", "");
    }

    private static boolean containsCjk(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c >= 0x3400 && c <= 0x9FFF) return true;
        }
        return false;
    }

    private static String resolutionLabel(String value) {
        if (value == null) return null;
        Matcher m = Pattern.compile("(\\d{3,5})\\s*[x×]\\s*(\\d{3,5})").matcher(value);
        if (!m.find()) return null;
        int width = Integer.parseInt(m.group(1));
        int height = Integer.parseInt(m.group(2));
        int shortSide = Math.min(width, height);
        if (shortSide >= 2160) return "4K";
        if (shortSide >= 1440) return "2K 超清";
        if (shortSide >= 1080) return "1080P 高清";
        if (shortSide >= 720) return "720P 清晰";
        if (shortSide >= 480) return "480P 流畅";
        if (shortSide >= 360) return "360P 极速";
        return shortSide + "P";
    }

    private static String bitrateLabel(long bitsPerSecond) {
        if (bitsPerSecond >= 1000000) {
            double mbps = bitsPerSecond / 1000000.0;
            String text = mbps == Math.floor(mbps) ? String.valueOf((long) mbps) : String.format(java.util.Locale.US, "%.1f", mbps);
            return text + " Mbps";
        }
        return Math.round(bitsPerSecond / 1000.0) + " Kbps";
    }
}
