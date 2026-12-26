package com.tingfeng.util.java.base.arch;

import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 全局架构边界扫描测试（源码级、零第三方依赖、Java 8 可运行）。
 *
 * <p>守护以下结构约束：</p>
 * <ol>
 *   <li>支撑层 {@code support.*} 只依赖自身与 JDK（日志可选 SLF4J）；</li>
 *   <li>{@code common.constant}、{@code lang.base}、{@code cache}、{@code io.cache.exception}
 *       等基础包不依赖同领域上层或其他领域；</li>
 *   <li>分层方向：{@code io.cache.store} 不反向依赖流层（除共享异常包），
 *       {@code file.strategy} 不反向依赖 {@code file} 门面层，{@code net} 核心不依赖
 *       {@code net.soap}；</li>
 *   <li>跨领域包（忽略父子包嵌套）之间不存在循环依赖。</li>
 * </ol>
 */
public class ArchitectureBoundaryTest {

    private static final String BASE = "com.tingfeng.util.java.base";
    private static final String MAIN_SRC = "src/main/java";
    private static final String MAIN_BASE = MAIN_SRC + "/" + BASE.replace('.', '/');

    private static final Pattern IMPORT_PATTERN = Pattern.compile(
            "(?m)^\\s*import\\s+(?:static\\s+)?(" + Pattern.quote(BASE) + "\\.[A-Za-z0-9_.]+)\\s*;");
    private static final Pattern PACKAGE_PATTERN = Pattern.compile("(?m)^\\s*package\\s+([A-Za-z0-9_.]+)\\s*;");

    @Test
    public void selfContainedPackagesHaveNoOutsideDependencies() throws IOException {
        File root = locateProjectRoot();
        assertOnlyProjectImportsWithin(root, "support", "com.tingfeng.util.java.base.support");
        assertOnlyProjectImportsWithin(root, "common/constant", "com.tingfeng.util.java.base.common.constant");
        assertOnlyProjectImportsWithin(root, "lang/base", "com.tingfeng.util.java.base.lang.base");
        assertOnlyProjectImportsWithin(root, "cache", "com.tingfeng.util.java.base.cache");
        assertOnlyProjectImportsWithin(root, "io/cache/exception", "com.tingfeng.util.java.base.io.cache.exception");
    }

    private void assertOnlyProjectImportsWithin(File root, String relDir, String allowedPrefix) throws IOException {
        List<File> files = collectJavaFiles(new File(root, MAIN_BASE + "/" + relDir));
        Assert.assertFalse("目录下没有 Java 源文件: " + relDir, files.isEmpty());
        StringBuilder violations = new StringBuilder();
        for (File file : files) {
            for (String imp : projectImports(readFile(file))) {
                boolean inside = imp.equals(allowedPrefix) || imp.startsWith(allowedPrefix + ".");
                if (!inside) {
                    violations.append(relPath(root, file)).append(" 不应依赖 ").append(imp).append('\n');
                }
            }
        }
        Assert.assertTrue(relDir + " 存在越界依赖:\n" + violations, violations.length() == 0);
    }

    @Test
    public void layeredPackagesDoNotDependOnUpperLayers() throws IOException {
        File root = locateProjectRoot();
        StringBuilder violations = new StringBuilder();

        // io.cache.store 只允许依赖 store 自身、共享异常包与支撑包
        String storePrefix = BASE + ".io.cache.store";
        String streamPrefix = BASE + ".io.cache";
        for (File file : collectJavaFiles(new File(root, MAIN_BASE + "/io/cache/store"))) {
            for (String imp : projectImports(readFile(file))) {
                boolean allowed = !imp.startsWith(streamPrefix + ".")
                        || imp.startsWith(storePrefix + ".")
                        || imp.startsWith(BASE + ".io.cache.exception.");
                if (!allowed) {
                    violations.append(relPath(root, file)).append(" 存储层不应依赖流层: ").append(imp).append('\n');
                }
            }
        }

        // file.strategy 不依赖 file 门面层（仅允许自身策略包）
        String filePrefix = BASE + ".file";
        String strategyPrefix = BASE + ".file.strategy";
        for (File file : collectJavaFiles(new File(root, MAIN_BASE + "/file/strategy"))) {
            for (String imp : projectImports(readFile(file))) {
                if (imp.startsWith(filePrefix + ".") && !imp.startsWith(strategyPrefix + ".")) {
                    violations.append(relPath(root, file)).append(" 策略层不应依赖 file 门面层: ").append(imp).append('\n');
                }
            }
        }

        // net 核心（不含 net.soap）不依赖 net.soap
        String soapPrefix = BASE + ".net.soap";
        for (File file : collectJavaFiles(new File(root, MAIN_BASE + "/net"))) {
            String rel = relPath(root, file);
            if (rel.contains("/net/soap/")) {
                continue;
            }
            for (String imp : projectImports(readFile(file))) {
                if (imp.startsWith(soapPrefix + ".")) {
                    violations.append(rel).append(" net 核心不应依赖 net.soap: ").append(imp).append('\n');
                }
            }
        }

        Assert.assertTrue("存在反向/越层依赖:\n" + violations, violations.length() == 0);
    }

    @Test
    public void noCrossDomainPackageCycles() throws IOException {
        File root = locateProjectRoot();
        File mainBase = new File(root, MAIN_BASE);
        List<File> files = collectJavaFiles(mainBase);

        Map<String, String> classToPackage = new HashMap<String, String>();
        List<File> allFiles = collectJavaFiles(new File(root, MAIN_SRC));
        for (File file : allFiles) {
            String source = stripComments(readFile(file));
            Matcher pm = PACKAGE_PATTERN.matcher(source);
            if (!pm.find()) {
                continue;
            }
            String pkg = pm.group(1);
            if (!pkg.startsWith(BASE + ".")) {
                continue;
            }
            String rel = relPath(root, file);
            String simple = file.getName().substring(0, file.getName().length() - ".java".length());
            classToPackage.put(pkg + "." + simple, pkg);
        }

        Map<String, Set<String>> graph = new LinkedHashMap<String, Set<String>>();
        for (String pkg : classToPackage.values()) {
            if (!graph.containsKey(pkg)) {
                graph.put(pkg, new LinkedHashSet<String>());
            }
        }
        for (File file : allFiles) {
            String source = stripComments(readFile(file));
            Matcher pm = PACKAGE_PATTERN.matcher(source);
            if (!pm.find()) {
                continue;
            }
            String from = pm.group(1);
            if (!graph.containsKey(from)) {
                continue;
            }
            Matcher im = IMPORT_PATTERN.matcher(source);
            while (im.find()) {
                String targetClass = resolveClass(im.group(1), classToPackage.keySet());
                if (targetClass == null) {
                    continue;
                }
                String to = classToPackage.get(targetClass);
                if (to.equals(from) || to.startsWith(from + ".") || from.startsWith(to + ".")) {
                    continue;
                }
                graph.get(from).add(to);
            }
        }
        // 仅保留有源文件的包节点
        java.util.Set<String> present = new LinkedHashSet<String>();
        for (File file : files) {
            String source = stripComments(readFile(file));
            Matcher pm = PACKAGE_PATTERN.matcher(source);
            if (pm.find()) {
                present.add(pm.group(1));
            }
        }
        Map<String, Set<String>> filtered = new LinkedHashMap<String, Set<String>>();
        for (Map.Entry<String, Set<String>> e : graph.entrySet()) {
            if (!present.contains(e.getKey())) {
                continue;
            }
            Set<String> targets = new LinkedHashSet<String>();
            for (String t : e.getValue()) {
                if (present.contains(t)) {
                    targets.add(t);
                }
            }
            filtered.put(e.getKey(), targets);
        }

        Map<String, Integer> color = new HashMap<String, Integer>();
        List<String> stack = new ArrayList<String>();
        List<String> cycle = findCycle(filtered, color, stack);
        Assert.assertNull("发现跨领域包循环依赖: " + cycle, cycle);
    }

    private static List<String> findCycle(Map<String, Set<String>> graph, Map<String, Integer> color,
                                          List<String> stack) {
        for (String node : graph.keySet()) {
            List<String> cycle = dfs(node, graph, color, stack);
            if (cycle != null) {
                return cycle;
            }
        }
        return null;
    }

    private static List<String> dfs(String node, Map<String, Set<String>> graph, Map<String, Integer> color,
                                    List<String> stack) {
        color.put(node, 1);
        stack.add(node);
        for (String next : graph.get(node)) {
            Integer c = color.get(next);
            if (c == null) {
                List<String> cycle = dfs(next, graph, color, stack);
                if (cycle != null) {
                    return cycle;
                }
            } else if (c == 1) {
                List<String> cycle = new ArrayList<String>();
                int idx = stack.indexOf(next);
                cycle.addAll(stack.subList(idx, stack.size()));
                cycle.add(next);
                return cycle;
            }
        }
        stack.remove(stack.size() - 1);
        color.put(node, 2);
        return null;
    }

    private static String resolveClass(String imported, Set<String> knownClasses) {
        String cur = imported;
        while (cur != null && cur.contains(".")) {
            if (knownClasses.contains(cur)) {
                return cur;
            }
            cur = cur.substring(0, cur.lastIndexOf('.'));
        }
        return null;
    }

    private static List<String> projectImports(String source) {
        List<String> imports = new ArrayList<String>();
        Matcher m = IMPORT_PATTERN.matcher(stripComments(source));
        while (m.find()) {
            imports.add(m.group(1));
        }
        return imports;
    }

    private static File locateProjectRoot() {
        File dir = new File(System.getProperty("user.dir")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "src/main/java").isDirectory() && new File(dir, "pom.xml").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        throw new IllegalStateException("无法从 user.dir 定位项目根目录: " + System.getProperty("user.dir"));
    }

    private static List<File> collectJavaFiles(File dir) throws IOException {
        List<File> out = new ArrayList<File>();
        File[] children = dir.listFiles();
        if (children == null) {
            if (!dir.exists()) {
                throw new IOException("源码目录不存在: " + dir);
            }
            return out;
        }
        List<File> sorted = new ArrayList<File>(Arrays.asList(children));
        Collections.sort(sorted);
        for (File child : sorted) {
            if (child.isDirectory()) {
                out.addAll(collectJavaFiles(child));
            } else if (child.getName().endsWith(".java")) {
                out.add(child);
            }
        }
        return out;
    }

    private static String readFile(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static String relPath(File root, File file) throws IOException {
        String r = root.getCanonicalPath() + File.separator;
        String f = file.getCanonicalPath();
        return f.startsWith(r) ? f.substring(r.length()).replace('\\', '/') : f;
    }

    private static String stripComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        int len = source.length();
        boolean lineComment = false;
        boolean blockComment = false;
        while (i < len) {
            char c = source.charAt(i);
            char next = i + 1 < len ? source.charAt(i + 1) : '\0';
            if (lineComment) {
                if (c == '\n') {
                    lineComment = false;
                    out.append('\n');
                }
                i++;
                continue;
            }
            if (blockComment) {
                if (c == '*' && next == '/') {
                    blockComment = false;
                    i += 2;
                } else {
                    if (c == '\n') {
                        out.append('\n');
                    }
                    i++;
                }
                continue;
            }
            if (c == '/' && next == '/') {
                lineComment = true;
                i += 2;
                continue;
            }
            if (c == '/' && next == '*') {
                blockComment = true;
                i += 2;
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }
}
