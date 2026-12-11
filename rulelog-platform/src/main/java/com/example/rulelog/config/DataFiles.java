package com.example.rulelog.config;

import org.springframework.boot.system.ApplicationHome;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * app.data-dir 解析工具：相对路径锚定应用所在目录（jar/classes 所在），绝对路径直接使用。
 * 用于 seed 数据与 H2 文件库的路径一致。
 */
public final class DataFiles {

    private DataFiles() {
    }

    public static Path resolve(String dir) {
        Path p = Paths.get(dir);
        if (p.isAbsolute()) {
            return p;
        }
        try {
            ApplicationHome home = new ApplicationHome(DataFiles.class);
            Path base = home.getDir() == null ? null : home.getDir().toPath();
            if (base != null) {
                return base.resolve(p).normalize();
            }
        } catch (Exception e) {
            // 退化为工作目录
        }
        return Paths.get("").toAbsolutePath().resolve(p).normalize();
    }

    public static boolean exists(String dir, String file) {
        return Files.exists(resolve(dir).resolve(file));
    }
}