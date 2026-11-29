package com.fongmi.android.tv.mitao;

import com.fongmi.android.tv.bean.Site;
import com.github.catvod.utils.Prefers;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * MiTao interface auto-classification.
 *
 * Every site of an added subscription is classified into VOD (影视),
 * DRAMA (短剧) or LIVE (直播). Detection is name-keyword based; a manual
 * override chosen by the user in a switch-list edit mode always wins.
 * Unclassifiable sites fall back to VOD, per product spec.
 */
public final class SiteClassifier {

    public enum Kind {VOD, DRAMA, LIVE}

    private static final String KEY_PREFIX = "mitao_kind_";
    private static final String KEY_DRAMA_HOME = "mitao_drama_home";

    private static final String[] DRAMA_KEYS = {"短剧", "红果", "微剧", "剧场"};
    private static final String[] LIVE_KEYS = {"直播", "电视", "体育", "live"};

    private SiteClassifier() {
    }

    /** Effective kind of a site: manual override first, then detection. */
    public static Kind classify(Site site) {
        if (site == null) return Kind.VOD;
        String saved = Prefers.getString(KEY_PREFIX + site.getKey());
        if (saved != null && !saved.isEmpty()) {
            try {
                return Kind.valueOf(saved);
            } catch (IllegalArgumentException ignored) {
            }
        }
        return detect(site);
    }

    /** Pure name-based detection, ignoring any manual override. */
    public static Kind detect(Site site) {
        if (site == null) return Kind.VOD;
        String name = site.getName() == null ? "" : site.getName();
        String lower = name.toLowerCase();
        for (String key : DRAMA_KEYS) if (name.contains(key)) return Kind.DRAMA;
        for (String key : LIVE_KEYS) if (lower.contains(key)) return Kind.LIVE;
        return Kind.VOD;
    }

    public static void setKind(Site site, Kind kind) {
        if (site == null || kind == null) return;
        Prefers.put(KEY_PREFIX + site.getKey(), kind.name());
    }

    public static void clearKind(Site site) {
        if (site == null) return;
        Prefers.remove(KEY_PREFIX + site.getKey());
    }

    public static boolean isOverridden(Site site) {
        if (site == null) return false;
        String saved = Prefers.getString(KEY_PREFIX + site.getKey());
        return saved != null && !saved.isEmpty();
    }

    /** Separator rows inside subscription configs ("--- 1 ---" style). */
    public static boolean isSeparator(Site site) {
        if (site == null) return true;
        String name = site.getName() == null ? "" : site.getName().trim();
        return name.startsWith("---") || name.isEmpty();
    }

    public static List<Site> filter(List<Site> sites, Kind kind) {
        List<Site> out = new ArrayList<>();
        if (sites == null) return out;
        for (Site site : sites) {
            if (isSeparator(site)) continue;
            if (classify(site) == kind) out.add(site);
        }
        return out;
    }

    public static Map<Kind, List<Site>> group(List<Site> sites) {
        Map<Kind, List<Site>> map = new EnumMap<>(Kind.class);
        for (Kind kind : Kind.values()) map.put(kind, new ArrayList<>());
        if (sites != null) {
            for (Site site : sites) {
                if (isSeparator(site)) continue;
                map.get(classify(site)).add(site);
            }
        }
        return map;
    }

    /** The site currently selected for the short-drama tab. */
    public static Site getDramaHome(List<Site> sites) {
        List<Site> dramas = filter(sites, Kind.DRAMA);
        if (dramas.isEmpty()) return null;
        String key = Prefers.getString(KEY_DRAMA_HOME);
        if (key != null) {
            for (Site site : dramas) if (site.getKey().equals(key)) return site;
        }
        return dramas.get(0);
    }

    public static void setDramaHome(Site site) {
        if (site == null) return;
        Prefers.put(KEY_DRAMA_HOME, site.getKey());
    }

    private static final String KEY_LIVE_HOME = "mitao_live_home";

    /** The site currently selected for the live tab. */
    public static Site getLiveHome(List<Site> sites) {
        List<Site> lives = filter(sites, Kind.LIVE);
        if (lives.isEmpty()) return null;
        String key = Prefers.getString(KEY_LIVE_HOME);
        if (key != null) {
            for (Site site : lives) if (site.getKey().equals(key)) return site;
        }
        return lives.get(0);
    }

    public static void setLiveHome(Site site) {
        if (site == null) return;
        Prefers.put(KEY_LIVE_HOME, site.getKey());
    }
}
