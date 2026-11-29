package org.telegram.messenger;

import org.json.JSONObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

public final class GlassgramUsernameBubbles {
    public static final GlassgramUsernameBubbles DEFAULT = new GlassgramUsernameBubbles(false, 0, Collections.emptyMap());
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{1,32}");
    private static final Pattern COLOR_KEY = Pattern.compile("[0-9a-f]{16}");
    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final int[] DEFAULT_COLORS = {0xFF7D6BDD, 0xFF3E91E1, 0xFF18A6AB, 0xFF44A77B, 0xFFE28158, 0xFFD960A0};

    public final boolean enabled;
    final long revision;
    private final Map<String, Integer> colors;

    private GlassgramUsernameBubbles(boolean enabled, long revision, Map<String, Integer> colors) {
        this.enabled = enabled;
        this.revision = revision;
        this.colors = colors;
    }

    static GlassgramUsernameBubbles parse(JSONObject settings) {
        if (settings == null) return DEFAULT;
        final HashMap<String, Integer> colors = new HashMap<>();
        final JSONObject values = settings.optJSONObject("colors");
        if (values != null) {
            for (Iterator<String> it = values.keys(); it.hasNext();) {
                final String key = it.next();
                final String color = values.optString(key);
                if (COLOR_KEY.matcher(key).matches() && COLOR.matcher(color).matches()) {
                    colors.put(key, 0xFF000000 | Integer.parseInt(color.substring(1), 16));
                }
            }
        }
        return new GlassgramUsernameBubbles(settings.optBoolean("enabled"), settings.optLong("revision"), colors);
    }

    public static List<String> activeNames(TLRPC.User user) {
        if (user == null || user.usernames == null || user.usernames.isEmpty()) return Collections.emptyList();
        final ArrayList<String> names = new ArrayList<>();
        final HashSet<String> seen = new HashSet<>();
        for (TLRPC.TL_username username : user.usernames) {
            if (username != null && username.active && !username.editable && username.username != null
                    && USERNAME.matcher(username.username).matches() && seen.add(username.username.toLowerCase(Locale.ROOT))) {
                names.add(username.username);
            }
        }
        return names;
    }

    public int colorFor(String username) {
        final long hash = hash(username);
        return colors.getOrDefault(colorKey(hash), DEFAULT_COLORS[(int) ((hash & Long.MAX_VALUE) % DEFAULT_COLORS.length)]);
    }

    public static String colorKey(String username) {
        return colorKey(hash(username));
    }

    private static String colorKey(long hash) {
        return String.format(Locale.ROOT, "%016x", hash);
    }

    public static long visualId(String username) {
        return 0xC000000000000000L | (hash(username) & 0x3FFFFFFFFFFFFFFFL);
    }

    private static long hash(String username) {
        final String normalized = username.toLowerCase(Locale.ROOT);
        long hash = 0xcbf29ce484222325L;
        for (int i = 0; i < normalized.length(); i++) {
            hash = (hash ^ normalized.charAt(i)) * 0x100000001b3L;
        }
        return hash;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof GlassgramUsernameBubbles)) return false;
        final GlassgramUsernameBubbles settings = (GlassgramUsernameBubbles) other;
        return enabled == settings.enabled && revision == settings.revision && colors.equals(settings.colors);
    }

    @Override
    public int hashCode() {
        return Objects.hash(enabled, revision, colors);
    }
}
