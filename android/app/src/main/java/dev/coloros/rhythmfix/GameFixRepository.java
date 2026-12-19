package dev.coloros.rhythmfix;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 负责自动发现游戏助手与 GameManager 中的游戏包名，以及读写 ColorOS 三指/四指防误触键值。
 */
public class GameFixRepository {

    public interface CommandRunner {
        String run(String cmd) throws Exception;
    }

    public static final class GameEntry {
        public final String packageName;
        public final String label;
        public final Drawable icon;
        public final String preventValue;
        public final String screenshotValue;
        public final String fourFingerValue;
        public final boolean fromAssistant;
        public final boolean fromGameManager;

        public GameEntry(
                String packageName,
                String label,
                Drawable icon,
                String preventValue,
                String screenshotValue,
                String fourFingerValue,
                boolean fromAssistant,
                boolean fromGameManager
        ) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
            this.preventValue = preventValue;
            this.screenshotValue = screenshotValue;
            this.fourFingerValue = fourFingerValue;
            this.fromAssistant = fromAssistant;
            this.fromGameManager = fromGameManager;
        }

        public boolean isFixed() {
            return "1".equals(preventValue)
                    && "1".equals(screenshotValue)
                    && "1".equals(fourFingerValue);
        }

        public boolean hasFourFingerKey() {
            return fourFingerValue != null && !"null".equals(fourFingerValue) && !fourFingerValue.isEmpty();
        }
    }

    private static final String KEY_PREVENT_SUFFIX = "oplus_games_prevent_mistaken_touch_switch_key";
    private static final String KEY_SHOT_SUFFIX = "oplus_games_screen_shot_prevent_mistaken_touch_switch_key";
    private static final String KEY_FOUR_SUFFIX = "oplus_games_four_finger_prevent_mistaken_touch_switch_key";

    private static final Pattern VALID_PKG = Pattern.compile("^[a-zA-Z0-9._]+$");
    private static final Pattern SECURE_GAME_KEY = Pattern.compile("^([a-zA-Z0-9._]+)oplus_games_.*_prevent_mistaken_touch_switch_key=(.*)$");
    private static final Pattern DUMPSYS_GAME_PKG = Pattern.compile("package\\s+([a-zA-Z0-9._]+)");

    public static boolean isValidPackageName(String pkg) {
        return pkg != null && VALID_PKG.matcher(pkg).matches() && pkg.contains(".");
    }

    public static List<GameEntry> loadGames(PackageManager pm, CommandRunner runner) throws Exception {
        String installedRaw = runner.run("pm list packages");
        Set<String> installed = new HashSet<>();
        for (String line : installedRaw.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("package:")) {
                String pkg = trimmed.substring("package:".length()).trim();
                if (isValidPackageName(pkg)) {
                    installed.add(pkg);
                }
            }
        }

        String secureRaw = runner.run("settings list secure");
        Map<String, String> secureMap = new HashMap<>();
        Set<String> fromAssistant = new HashSet<>();
        for (String line : secureRaw.split("\\r?\\n")) {
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = line.substring(0, eq).trim();
            String val = line.substring(eq + 1).trim();
            if (key.contains("oplus_games_") && key.contains("prevent_mistaken_touch_switch_key")) {
                secureMap.put(key, val);
                Matcher m = SECURE_GAME_KEY.matcher(line.trim());
                if (m.matches()) {
                    String pkg = m.group(1);
                    if (isValidPackageName(pkg)) {
                        fromAssistant.add(pkg);
                    }
                }
            }
        }

        Set<String> fromGameManager = new HashSet<>();
        String dumpsysRaw = runner.run("dumpsys game");
        for (String line : dumpsysRaw.split("\\r?\\n")) {
            Matcher m = DUMPSYS_GAME_PKG.matcher(line);
            if (m.find()) {
                String pkg = m.group(1);
                if (isValidPackageName(pkg)) {
                    fromGameManager.add(pkg);
                }
            }
        }

        Set<String> merged = new HashSet<>();
        merged.addAll(fromAssistant);
        merged.addAll(fromGameManager);

        List<GameEntry> entries = new ArrayList<>();
        for (String pkg : merged) {
            if (!installed.contains(pkg)) {
                continue;
            }
            entries.add(buildEntry(pm, pkg, secureMap, fromAssistant.contains(pkg), fromGameManager.contains(pkg)));
        }

        Collections.sort(entries, new Comparator<GameEntry>() {
            @Override
            public int compare(GameEntry a, GameEntry b) {
                // 未修复的排在前面，便于用户一眼看到
                if (a.isFixed() != b.isFixed()) {
                    return a.isFixed() ? 1 : -1;
                }
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return entries;
    }

    private static GameEntry buildEntry(
            PackageManager pm,
            String pkg,
            Map<String, String> secureMap,
            boolean fromAssistant,
            boolean fromGameManager
    ) {
        String label = pkg;
        Drawable icon = null;
        try {
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            CharSequence cs = pm.getApplicationLabel(info);
            if (cs != null && cs.length() > 0) {
                label = cs.toString();
            }
            icon = pm.getApplicationIcon(info);
        } catch (PackageManager.NameNotFoundException ignored) {
        }

        return new GameEntry(
                pkg,
                label,
                icon,
                secureMap.get(pkg + KEY_PREVENT_SUFFIX),
                secureMap.get(pkg + KEY_SHOT_SUFFIX),
                secureMap.get(pkg + KEY_FOUR_SUFFIX),
                fromAssistant,
                fromGameManager
        );
    }

    public static void setFixed(CommandRunner runner, String pkg, boolean enable) throws Exception {
        if (!isValidPackageName(pkg)) {
            throw new IllegalArgumentException("无效包名: " + pkg);
        }
        if (enable) {
            runner.run(
                    "settings put secure " + pkg + KEY_PREVENT_SUFFIX + " 1; " +
                    "settings put secure " + pkg + KEY_SHOT_SUFFIX + " 1; " +
                    "settings put secure " + pkg + KEY_FOUR_SUFFIX + " 1"
            );
        } else {
            runner.run("settings put secure " + pkg + KEY_FOUR_SUFFIX + " 0");
        }
    }

    public static final class InstalledApp {
        public final String packageName;
        public final String label;
        public final Drawable icon;

        public InstalledApp(String packageName, String label, Drawable icon) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
        }
    }

    public static List<InstalledApp> loadUserApps(PackageManager pm, Set<String> excludePkgs) {
        List<ApplicationInfo> installed = pm.getInstalledApplications(0);
        List<InstalledApp> result = new ArrayList<>();
        for (ApplicationInfo info : installed) {
            String pkg = info.packageName;
            if (!isValidPackageName(pkg)) {
                continue;
            }
            if (excludePkgs != null && excludePkgs.contains(pkg)) {
                continue;
            }
            boolean isSystem = (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (info.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            if (isSystem) {
                continue;
            }
            // 仅列出有桌面启动入口的用户应用，保持列表清爽
            if (pm.getLaunchIntentForPackage(pkg) == null) {
                continue;
            }
            CharSequence cs = pm.getApplicationLabel(info);
            String label = (cs != null && cs.length() > 0) ? cs.toString() : pkg;
            Drawable icon = null;
            try {
                icon = pm.getApplicationIcon(info);
            } catch (Exception ignored) {
            }
            result.add(new InstalledApp(pkg, label, icon));
        }
        Collections.sort(result, new Comparator<InstalledApp>() {
            @Override
            public int compare(InstalledApp a, InstalledApp b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return result;
    }

    public static void setPackagesFixed(CommandRunner runner, List<String> pkgs, boolean enable) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String pkg : pkgs) {
            if (!isValidPackageName(pkg)) {
                continue;
            }
            if (enable) {
                sb.append("settings put secure ").append(pkg).append(KEY_PREVENT_SUFFIX).append(" 1; ");
                sb.append("settings put secure ").append(pkg).append(KEY_SHOT_SUFFIX).append(" 1; ");
                sb.append("settings put secure ").append(pkg).append(KEY_FOUR_SUFFIX).append(" 1; ");
            } else {
                sb.append("settings put secure ").append(pkg).append(KEY_FOUR_SUFFIX).append(" 0; ");
            }
        }
        if (sb.length() > 0) {
            runner.run(sb.toString());
        }
    }

    public static void setAllFixed(CommandRunner runner, List<GameEntry> games, boolean enable) throws Exception {
        List<String> pkgs = new ArrayList<>(games.size());
        for (GameEntry game : games) {
            pkgs.add(game.packageName);
        }
        setPackagesFixed(runner, pkgs, enable);
    }

    public static boolean checkRootAvailable() {
        Process process = null;
        try {
            process = new ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start();
            String out = readFully(process.getInputStream());
            int code = process.waitFor();
            return code == 0 && out.contains("uid=0");
        } catch (IOException | InterruptedException e) {
            return false;
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    public static String runAsRoot(String cmd) throws IOException, InterruptedException {
        Process process = null;
        try {
            process = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            String out = readFully(process.getInputStream());
            process.waitFor();
            return out;
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    private static String readFully(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int len;
        while ((len = in.read(buf)) != -1) {
            out.write(buf, 0, len);
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }
}
