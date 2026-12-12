#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
生成兼容性矩阵的 Maven 工程。

每个组合独立成目录，共享同一份测试源（../shared），
保证不同版本验证的是完全相同的语义，结果可比较。
"""
import io
import os
import shutil

BASE = os.path.dirname(os.path.abspath(__file__))
COMPAT = os.path.join(BASE, "compat")

POM_TEMPLATE = """<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <groupId>com.aoizz.jncrypt.compat</groupId>
    <artifactId>{artifact}</artifactId>
    <version>1.0.0</version>

    <properties>
        <maven.compiler.source>1.8</maven.compiler.source>
        <maven.compiler.target>1.8</maven.compiler.target>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
    </properties>

    <dependencies>
        <dependency>
            <groupId>com.aoizz</groupId>
            <artifactId>jncrypt-core</artifactId>
            <version>0.1.1-SNAPSHOT</version>
        </dependency>
{deps}
        <dependency>
            <groupId>org.slf4j</groupId>
            <artifactId>slf4j-api</artifactId>
            <version>1.7.36</version>
        </dependency>

        <dependency>
            <groupId>com.h2database</groupId>
            <artifactId>h2</artifactId>
            <version>2.2.224</version>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.junit.jupiter</groupId>
            <artifactId>junit-jupiter</artifactId>
            <version>5.10.2</version>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-compiler-plugin</artifactId>
                <version>3.13.0</version>
                <configuration>
                    <source>1.8</source>
                    <target>1.8</target>
                    <encoding>UTF-8</encoding>
                </configuration>
            </plugin>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-surefire-plugin</artifactId>
                <version>3.2.5</version>
                <configuration>
                    <argLine>-Dfile.encoding=UTF-8</argLine>
                </configuration>
            </plugin>
            <plugin>
                <groupId>org.codehaus.mojo</groupId>
                <artifactId>build-helper-maven-plugin</artifactId>
                <version>3.5.0</version>
                <executions>
                    <execution>
                        <id>add-shared-test-source</id>
                        <phase>generate-test-sources</phase>
                        <goals><goal>add-test-source</goal></goals>
                        <configuration>
                            <sources>
                                <source>${{project.basedir}}/../shared/src/test/java</source>
                            </sources>
                        </configuration>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
</project>
"""

DEP = """        <dependency>
            <groupId>{g}</groupId>
            <artifactId>{a}</artifactId>
            <version>{v}</version>
        </dependency>"""


def artifact(g, a, v):
    return DEP.format(g=g, a=a, v=v)


def native_pom(mybatis_version):
    return POM_TEMPLATE.format(
        artifact="native-mybatis-%s" % mybatis_version.replace(".", ""),
        deps=artifact("org.mybatis", "mybatis", mybatis_version))


def mp_pom(mp_version, spring_boot_major):
    """MP 3.5.9+ 把 jsqlparser 拆出；boot3 用不同 starter。"""
    deps = []
    parts = tuple(int(x) for x in mp_version.split("."))
    if parts >= (3, 5, 9):
        deps.append(artifact("com.baomidou", "mybatis-plus-jsqlparser", mp_version))
    deps.append(artifact("com.baomidou", "mybatis-plus", mp_version))
    if spring_boot_major >= 3:
        deps.append(artifact("org.springframework", "spring-jdbc", "6.1.14"))
        deps.append(artifact("org.springframework", "spring-context", "6.1.14"))
        deps.append(artifact("org.mybatis", "mybatis-spring", "3.0.3"))
    else:
        deps.append(artifact("org.springframework", "spring-jdbc", "5.3.39"))
        deps.append(artifact("org.springframework", "spring-context", "5.3.39"))
        deps.append(artifact("org.mybatis", "mybatis-spring", "2.1.2"))
    return POM_TEMPLATE.format(
        artifact="mp-%s-boot%d" % (mp_version.replace(".", ""), spring_boot_major),
        deps="\n".join(deps))


def write_module(name, pom_content, test_src_from):
    """生成模块。已存在的目录只更新 pom，绝不删除——避免误删用户改动。"""
    d = os.path.join(COMPAT, name)
    os.makedirs(d, exist_ok=True)
    io.open(os.path.join(d, "pom.xml"), "w", encoding="utf-8").write(pom_content)

    tdir = os.path.join(d, "src", "test", "java", "com", "aoizz", "jncrypt", "compat")
    os.makedirs(tdir, exist_ok=True)
    if test_src_from and os.path.isfile(test_src_from):
        dst = os.path.join(tdir, os.path.basename(test_src_from))
        if not os.path.isfile(dst):
            shutil.copy(test_src_from, dst)
    return d


def main():
    # 组合定义：(目录名, pom 生成函数, 测试源来源)
    mp_test = os.path.join(COMPAT, "mp-355", "src", "test", "java",
                           "com", "aoizz", "jncrypt", "compat",
                           "MybatisPlusCompatTest.java")
    native_test = os.path.join(COMPAT, "jdk8-baseline", "src", "test", "java",
                               "com", "aoizz", "jncrypt", "compat",
                               "NativeMyBatisCompatTest.java")

    cases = [
        # 原生 MyBatis 版本跨度
        ("mybatis-3515", native_pom("3.5.15"), native_test),
        ("mybatis-3516", native_pom("3.5.16"), native_test),
        ("mybatis-3519", native_pom("3.5.19"), native_test),
        # MyBatis-Plus 版本跨度（Spring 5 / Boot 2.x 生态）
        ("mp-355", mp_pom("3.5.5", 2), mp_test),
        ("mp-359", mp_pom("3.5.9", 2), mp_test),
        ("mp-3517", mp_pom("3.5.17", 2), mp_test),
        # MyBatis-Plus + Spring 6 / Boot 3 生态
        ("mp-359-boot3", mp_pom("3.5.9", 3), mp_test),
        ("mp-3517-boot3", mp_pom("3.5.17", 3), mp_test),
    ]

    for name, pom, src in cases:
        d = write_module(name, pom, src)
        print("generated %s" % d)


if __name__ == "__main__":
    main()
