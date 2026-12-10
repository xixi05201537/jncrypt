#!/usr/bin/env bash
# 兼容性矩阵：JDK × MyBatis × MyBatis-Plus
set -u
BASE="$(cd "$(dirname "$0")" && pwd)"
MVN=/c/Users/31421/.m2/wrapper/dists/apache-maven-3.9.16/56ba1f9f/bin/mvn

JDK8="$HOME/.jdks/corretto-1.8.0_514"
JDK17="/c/Program Files/Eclipse Adoptium/jdk-17.0.20.101-hotspot"
JDK11="$HOME/.jdks/ms-11.0.33.1"
JDK25="$HOME/.jdks/openjdk-25.0.2"
JDK26="$HOME/.jdks/openjdk-26.0.2.1"
JDK21="$HOME/.jdks/oracle_open_jdk-21"
JDK24="$HOME/.jdks/temurin-24"

RESULT_DIR="$BASE/matrix-results"
mkdir -p "$RESULT_DIR"

PASS=0; FAIL=0; SKIP=0
PASSED=(); FAILED=(); SKIPPED=()

run_case() {
    local name="$1" jdk="$2" dir="$3"
    local log="$RESULT_DIR/$name.log"

    if [ ! -d "$jdk" ]; then
        echo "▶ $name  [SKIP] JDK 不存在: $jdk"
        SKIP=$((SKIP+1)); SKIPPED+=("$name")
        return
    fi
    if [ ! -d "$dir" ]; then
        echo "▶ $name  [SKIP] 目录不存在"
        SKIP=$((SKIP+1)); SKIPPED+=("$name")
        return
    fi

    local jv
    jv=$("$jdk/bin/java" -version 2>&1 | head -1 | sed -E 's/.*"([^"]+)".*/\1/')
    printf "▶ %-22s JDK %-10s " "$name" "$jv"

    # 先清理，杜绝上一次的报告被误读为本次结果
    rm -rf "$dir/target/surefire-reports"

    JAVA_HOME="$jdk" "$MVN" -f "$dir/pom.xml" test > "$log" 2>&1
    local rc=$?

    # 以 surefire 报告为准，而不是 Maven 退出码或被 -q 吞掉的输出
    local reports="$dir/target/surefire-reports"
    local total=0 failures=0 errors=0 saw=0
    if [ -d "$reports" ]; then
        while IFS= read -r line; do
            saw=1
            local t f e
            t=$(echo "$line" | sed -nE 's/Tests run: ([0-9]+).*/\1/p')
            f=$(echo "$line" | sed -nE 's/.*Failures: ([0-9]+).*/\1/p')
            e=$(echo "$line" | sed -nE 's/.*Errors: ([0-9]+).*/\1/p')
            total=$((total + ${t:-0}))
            failures=$((failures + ${f:-0}))
            errors=$((errors + ${e:-0}))
        done < <(grep -h "Tests run" "$reports"/*.txt 2>/dev/null)
    fi

    if [ "$rc" -eq 0 ] && [ "$saw" -eq 1 ] && [ "$failures" -eq 0 ] && [ "$errors" -eq 0 ]; then
        echo "[PASS] ${total} tests"
        PASS=$((PASS+1)); PASSED+=("$name (JDK $jv, ${total} tests)")
    else
        if [ "$saw" -eq 0 ]; then
            echo "[FAIL] 没有测试执行（编译失败或测试未发现）"
        else
            echo "[FAIL] tests=$total failures=$failures errors=$errors"
        fi
        FAIL=$((FAIL+1)); FAILED+=("$name (JDK $jv)")
    fi
}

echo "=================================================="
echo " Jncrypt 兼容性矩阵"
echo "=================================================="
echo

echo "── A. JDK 版本跨度（原生 MyBatis 3.5.16）──"
run_case "jdk8-mybatis"    "$JDK8"  "$BASE/compat/jdk8-baseline"
run_case "jdk11-mybatis"   "$JDK11" "$BASE/compat/mybatis-3516"
run_case "jdk17-mybatis"   "$JDK17" "$BASE/compat/mybatis-3516"
run_case "jdk21-mybatis"   "$JDK21" "$BASE/compat/mybatis-3516"
run_case "jdk24-mybatis"   "$JDK24" "$BASE/compat/mybatis-3516"
run_case "jdk25-mybatis"   "$JDK25" "$BASE/compat/mybatis-3516"
run_case "jdk26-mybatis"   "$JDK26" "$BASE/compat/mybatis-3516"

echo
echo "── B. MyBatis 版本跨度（JDK 17）──"
run_case "mybatis-328"     "$JDK17" "$BASE/compat/mybatis-328"
run_case "mybatis-331"     "$JDK17" "$BASE/compat/mybatis-331"
run_case "mybatis-341"     "$JDK17" "$BASE/compat/mybatis-341"
run_case "mybatis-346"     "$JDK17" "$BASE/compat/mybatis-346"
run_case "mybatis-3515"    "$JDK17" "$BASE/compat/mybatis-3515"
run_case "mybatis-3516"    "$JDK17" "$BASE/compat/mybatis-3516"
run_case "mybatis-3519"    "$JDK17" "$BASE/compat/mybatis-3519"

echo
echo "── C. MyBatis-Plus 版本跨度（JDK 17，Spring 5）──"
run_case "mp-355"          "$JDK17" "$BASE/compat/mp-355"
run_case "mp-359"          "$JDK17" "$BASE/compat/mp-359"
run_case "mp-3517"         "$JDK17" "$BASE/compat/mp-3517"

echo
echo "── D. MyBatis-Plus + Spring 6 / Boot 3（JDK 17）──"
run_case "mp-359-boot3"    "$JDK17" "$BASE/compat/mp-359-boot3"
run_case "mp-3517-boot3"   "$JDK17" "$BASE/compat/mp-3517-boot3"

echo
echo "── E. 高版本 JDK + MyBatis-Plus ──"
run_case "jdk11-mp-355"    "$JDK11" "$BASE/compat/mp-355"
run_case "jdk21-mp-355"    "$JDK21" "$BASE/compat/mp-355"
run_case "jdk24-mp-3517"   "$JDK24" "$BASE/compat/mp-3517"
run_case "jdk26-mp-3517"   "$JDK26" "$BASE/compat/mp-3517"

echo
echo "── F. JDK 8 + MyBatis-Plus（存量项目主力）──"
run_case "jdk8-mp-355"     "$JDK8"  "$BASE/compat/mp-355"

echo
echo "── G. 真实数据库 + MyBatis-Plus ──"
# 优先用 demo 工程的容器，其次用独立容器
MYSQL_CONTAINER=""
for c in jncrypt-demo-mysql jncrypt-mysql; do
    if docker exec "$c" mysqladmin ping -h127.0.0.1 -uroot -pjncrypt123 --silent >/dev/null 2>&1; then
        MYSQL_CONTAINER="$c"; break
    fi
done
if [ -n "$MYSQL_CONTAINER" ]; then
    docker exec "$MYSQL_CONTAINER" mysql -h127.0.0.1 -uroot -pjncrypt123         -e "CREATE DATABASE IF NOT EXISTS jncrypt_compat DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci" 2>/dev/null
    run_case "mp-mysql-3517"   "$JDK17" "$BASE/compat/mp-mysql"
else
    echo "▶ mp-mysql-3517        [SKIP] MySQL 容器不可用"
    echo "   docker run -d --name jncrypt-mysql \\"
    echo "     -e MYSQL_ROOT_PASSWORD=jncrypt123 -e MYSQL_DATABASE=jncrypt_compat \\"
    echo "     -p 13306:3306 mysql:8.4 \\"
    echo "     --character-set-server=utf8mb4 --collation-server=utf8mb4_unicode_ci"
    SKIP=$((SKIP+1)); SKIPPED+=("mp-mysql-3517")
fi

if docker exec jncrypt-pg pg_isready -U jncrypt -d jncrypt_compat >/dev/null 2>&1; then
    run_case "mp-pg-3517"      "$JDK17" "$BASE/compat/pg-mp"
else
    echo "▶ mp-pg-3517           [SKIP] PostgreSQL 容器不可用"
    echo "   docker run -d --name jncrypt-pg \\"
    echo "     -e POSTGRES_PASSWORD=jncrypt123 -e POSTGRES_USER=jncrypt \\"
    echo "     -e POSTGRES_DB=jncrypt_compat -p 15432:5432 postgres:17"
    SKIP=$((SKIP+1)); SKIPPED+=("mp-pg-3517")
fi

echo
echo "=================================================="
echo " 通过 $PASS / 失败 $FAIL / 跳过 $SKIP"
if [ ${#FAILED[@]} -gt 0 ]; then
    echo
    echo " 失败项："
    for f in "${FAILED[@]}"; do echo "   ✗ $f"; done
fi
if [ ${#SKIPPED[@]} -gt 0 ]; then
    echo " 跳过项："
    for s in "${SKIPPED[@]}"; do echo "   - $s"; done
fi
echo "=================================================="
[ "$FAIL" -eq 0 ]
