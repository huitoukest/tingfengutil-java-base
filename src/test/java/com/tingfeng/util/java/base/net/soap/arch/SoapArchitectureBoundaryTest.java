package com.tingfeng.util.java.base.net.soap.arch;

import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SOAP 模块架构与 JDK 8 兼容边界扫描测试（纯源码扫描，任何 JDK 均可运行）。
 *
 * <p>守护四条红线：
 * <ol>
 *   <li>{@code net} 核心（不含 {@code net/soap}）不反向依赖 {@code net.soap}，且历史 {@code web} 包已删除；</li>
 *   <li>默认加载路径不引用 JDK 9+ 移除的 Java EE API（JAXB/JAF 仅可在 Jaxb 前缀或 SoapProxy 前缀的隔离类中）；</li>
 *   <li>主代码仅使用 Java 8 API，无 Java 9+ 集合工厂/IO 方法/{@code java.net.http}；</li>
 *   <li>pom.xml 未引入 SOAP 第三方依赖，且 source/target 仍为 1.8。</li>
 * </ol>
 *
 * @author huitoukest
 */
public class SoapArchitectureBoundaryTest {

    private static final String NET_ROOT = "src/main/java/com/tingfeng/util/java/base/net";
    private static final String SOAP_ROOT = NET_ROOT + "/soap";
    private static final String WEB_ROOT = "src/main/java/com/tingfeng/util/java/base/web";

    private static final String[] GLOBALLY_FORBIDDEN_EE_TOKENS = {
            "javax.xml.soap", "javax.jws", "javax.xml.ws", "com.sun."
    };
    private static final String[] JAXB_ONLY_TOKENS = {
            "javax.xml.bind", "javax.activation"
    };
    private static final String[] JAVA9_PLUS_TOKENS = {
            "List.of(", "Set.of(", "Map.of(", ".readAllBytes()", ".isBlank(",
            "Files.readString(", "Files.writeString(", "Path.of(",
            "java.net.http", "Optional.isEmpty(", "String.repeat("
    };
    private static final String[] FORBIDDEN_POM_ARTIFACTS = {
            "jakarta.xml.bind", "jaxb", "cxf", "axis2", "woodstox",
            "stax", "saaj", "wsdl4j", "jax-ws", "activation-api"
    };
    private static final String[] CORE_CLASSES = {
            "com.tingfeng.util.java.base.net.soap.SoapVersion",
            "com.tingfeng.util.java.base.net.soap.SoapException",
            "com.tingfeng.util.java.base.net.soap.SoapFault",
            "com.tingfeng.util.java.base.net.soap.SoapFaultException",
            "com.tingfeng.util.java.base.net.soap.SoapCall",
            "com.tingfeng.util.java.base.net.soap.SoapResponse",
            "com.tingfeng.util.java.base.net.soap.SoapResponseMeta",
            "com.tingfeng.util.java.base.net.soap.SoapPayloadWriter",
            "com.tingfeng.util.java.base.net.soap.SoapPayloadMapper",
            "com.tingfeng.util.java.base.net.soap.SoapAttachment",
            "com.tingfeng.util.java.base.net.soap.SoapOut",
            "com.tingfeng.util.java.base.net.soap.SoapClient",
            "com.tingfeng.util.java.base.net.soap.WebServiceUtils",
            "com.tingfeng.util.java.base.net.soap.WsdlClient",
            "com.tingfeng.util.java.base.net.soap.annotation.SoapService",
            "com.tingfeng.util.java.base.net.soap.annotation.SoapMethod",
            "com.tingfeng.util.java.base.net.soap.annotation.SoapParam",
            "com.tingfeng.util.java.base.net.soap.annotation.SoapResult",
            "com.tingfeng.util.java.base.net.soap.annotation.SoapBinding",
            "com.tingfeng.util.java.base.net.soap.annotation.SoapFault",
            "com.tingfeng.util.java.base.net.soap.inter.SoapPayloadCodec",
            "com.tingfeng.util.java.base.net.soap.inter.WsdlParser"
    };

    @Test
    public void netCoreDoesNotDependOnSoapAndWebPackageRemoved() throws IOException {
        File root = locateProjectRoot();
        Assert.assertFalse("历史 web 包目录应已删除: " + WEB_ROOT,
                new File(root, WEB_ROOT).exists());

        File netDir = new File(root, NET_ROOT);
        Assert.assertTrue("net 源码目录不存在: " + netDir, netDir.isDirectory());
        File soapDir = new File(root, SOAP_ROOT).getCanonicalFile();

        List<File> files = new ArrayList<File>();
        collectJavaFiles(netDir, files);
        StringBuilder violations = new StringBuilder();
        int scanned = 0;
        for (File file : files) {
            if (file.getCanonicalFile().getPath().startsWith(soapDir.getPath() + File.separator)) {
                continue;
            }
            scanned++;
            String source = stripCommentsAndLiterals(readFile(file));
            String[] lines = source.split("\r?\n", -1);
            for (int i = 0; i < lines.length; i++) {
                if (lines[i].contains("com.tingfeng.util.java.base.net.soap")) {
                    violations.append(relPath(root, file)).append(':').append(i + 1)
                            .append(" net 核心禁止 import/引用 net.soap: ").append(lines[i].trim()).append('\n');
                }
            }
        }
        Assert.assertTrue("扫描了 " + scanned + " 个 net 核心文件\n" + violations,
                violations.length() == 0);
    }

    @Test
    public void soapDefaultClassesDoNotReferenceRemovedEeApis() throws IOException {
        File root = locateProjectRoot();
        List<File> files = new ArrayList<File>();
        collectJavaFiles(new File(root, SOAP_ROOT), files);
        Assert.assertFalse("net/soap 下尚无 Java 文件", files.isEmpty());

        StringBuilder violations = new StringBuilder();
        for (File file : files) {
            String name = file.getName();
            boolean jaxbIsolationFile = name.startsWith("Jaxb") || name.startsWith("SoapProxy");
            String source = stripCommentsAndLiterals(readFile(file));
            String[] lines = source.split("\r?\n", -1);
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                for (String token : GLOBALLY_FORBIDDEN_EE_TOKENS) {
                    if (line.contains(token)) {
                        violations.append(relPath(root, file)).append(':').append(i + 1)
                                .append(" 禁止引用已移除 API [" + token + "]: ").append(line.trim()).append('\n');
                    }
                }
                if (!jaxbIsolationFile) {
                    for (String token : JAXB_ONLY_TOKENS) {
                        if (line.contains(token)) {
                            violations.append(relPath(root, file)).append(':').append(i + 1)
                                    .append(" JAXB/JAF 只允许在 Jaxb*/SoapProxy* 隔离类中 ["
                                    + token + "]: ").append(line.trim()).append('\n');
                        }
                    }
                }
            }
        }
        Assert.assertTrue("默认加载路径不得引用 JDK 9+ 移除的 Java EE API\n" + violations,
                violations.length() == 0);
    }

    @Test
    public void soapSourcesUseOnlyJava8Apis() throws IOException {
        File root = locateProjectRoot();
        List<File> files = new ArrayList<File>();
        collectJavaFiles(new File(root, SOAP_ROOT), files);
        Assert.assertFalse("net/soap 下尚无 Java 文件", files.isEmpty());

        StringBuilder violations = new StringBuilder();
        for (File file : files) {
            String source = stripCommentsAndLiterals(readFile(file));
            String[] lines = source.split("\r?\n", -1);
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                for (String token : JAVA9_PLUS_TOKENS) {
                    if (line.contains(token)) {
                        violations.append(relPath(root, file)).append(':').append(i + 1)
                                .append(" 禁止使用 Java 9+ API [" + token + "]: ").append(line.trim()).append('\n');
                    }
                }
            }
        }
        Assert.assertTrue("Java 8 源码基线扫描失败\n" + violations, violations.length() == 0);
    }

    @Test
    public void pomHasNoSoapThirdPartyDependenciesAndTargetsJava8() throws IOException {
        String pom = readFile(new File(locateProjectRoot(), "pom.xml"));
        int start = pom.indexOf("<dependencies>");
        int end = pom.indexOf("</dependencies>", start);
        Assert.assertTrue("pom.xml 缺少 dependencies 段", start >= 0 && end > start);
        String dependencies = pom.substring(start, end);

        Pattern artifactPattern = Pattern.compile("<artifactId>\\s*([^<]+?)\\s*</artifactId>");
        Matcher matcher = artifactPattern.matcher(dependencies);
        List<String> artifacts = new ArrayList<String>();
        while (matcher.find()) {
            artifacts.add(matcher.group(1).toLowerCase(Locale.ROOT));
        }
        Assert.assertFalse("未发现任何依赖 artifact", artifacts.isEmpty());

        StringBuilder violations = new StringBuilder();
        for (String artifact : artifacts) {
            for (String token : FORBIDDEN_POM_ARTIFACTS) {
                if (artifact.contains(token)) {
                    violations.append("禁止的 SOAP 第三方依赖: ").append(artifact)
                            .append(" (命中 ").append(token).append(")\n");
                }
            }
        }
        Assert.assertTrue("SOAP 模块要求零第三方运行时依赖\n" + violations, violations.length() == 0);
        Assert.assertTrue("pom 应保持 source 1.8",
                Pattern.compile("<source>\\s*1\\.8\\s*</source>").matcher(pom).find());
        Assert.assertTrue("pom 应保持 target 1.8",
                Pattern.compile("<target>\\s*1\\.8\\s*</target>").matcher(pom).find());
    }

    @Test
    public void soapCoreClassesLoadWithoutStaticInitialization() throws ClassNotFoundException {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        int loaded = 0;
        for (String name : CORE_CLASSES) {
            // 并行泳道新增/调整类时以实际编译产物为准；存在则验证其类定义可加载。
            if (loader.getResource(name.replace('.', '/') + ".class") == null) {
                continue;
            }
            // initialize=false：只验证类定义不触发 JAXB 等可选依赖的静态初始化
            Class.forName(name, false, loader);
            loaded++;
        }
        Assert.assertTrue("未找到已编译的 SOAP 核心类（请先完成主代码编译）", loaded > 0);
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

    private static void collectJavaFiles(File dir, List<File> out) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            if (!dir.exists()) {
                throw new IOException("源码目录不存在: " + dir);
            }
            return;
        }
        List<File> sorted = new ArrayList<File>();
        Collections.addAll(sorted, children);
        Collections.sort(sorted);
        for (File child : sorted) {
            if (child.isDirectory()) {
                collectJavaFiles(child, out);
            } else if (child.getName().endsWith(".java")) {
                out.add(child);
            }
        }
    }

    private static String readFile(File file) throws IOException {
        byte[] bytes = Files.readAllBytes(file.toPath());
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static String relPath(File root, File file) throws IOException {
        String r = root.getCanonicalPath() + File.separator;
        String f = file.getCanonicalPath();
        return f.startsWith(r) ? f.substring(r.length()).replace('\\', '/') : f;
    }

    /**
     * 去掉注释与字符串/字符字面量内容（保留换行用于报告行号），
     * 避免 Javadoc 提及 “替代 javax.xml.ws.Holder” 或错误提示字符串造成误报。
     */
    private static String stripCommentsAndLiterals(String source) {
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
            if (c == '"' || c == '\'') {
                char quote = c;
                i++;
                while (i < len) {
                    char s = source.charAt(i);
                    if (s == '\\') {
                        i += 2;
                        continue;
                    }
                    if (s == quote) {
                        i++;
                        break;
                    }
                    if (s == '\n') {
                        out.append('\n');
                    }
                    i++;
                }
                out.append("\"\"");
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }
}
