#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
真实环境验证：对运行中的 Spring Boot 应用发 HTTP 请求，并直连 MySQL 查原始存储值。

证明三件事：
  1. 业务层传明文，数据库里存的是密文
  2. 查询接口返回的是解密后的明文（再按规则脱敏）
  3. 确定性加密字段支持用明文做等值查询

用法：python verify-live.py
"""
import json
import subprocess
import sys
import urllib.request
import urllib.parse
import urllib.error

BASE = "http://127.0.0.1:8080"
MYSQL_CMD = [
    "docker", "exec", "jncrypt-mysql",
    "mysql", "-h127.0.0.1", "-uroot", "-pjncrypt123", "-N", "-B", "jncrypt",
]

passed = []
failed = []


def check(name, condition, expected="", actual=""):
    if condition:
        passed.append(name)
        print("  [PASS] %s" % name)
    else:
        failed.append(name)
        print("  [FAIL] %s" % name)
        if expected or actual:
            print("         期望: %s" % expected)
            print("         实际: %s" % actual)


def http_get(path):
    try:
        with urllib.request.urlopen(BASE + path, timeout=10) as r:
            return r.read().decode("utf-8")
    except urllib.error.HTTPError as e:
        return e.read().decode("utf-8", "replace")
    except Exception as e:
        return "ERROR: %s" % e


def http_post(path, payload):
    data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(
        BASE + path, data=data,
        headers={"Content-Type": "application/json; charset=utf-8"},
        method="POST")
    try:
        with urllib.request.urlopen(req, timeout=10) as r:
            return r.read().decode("utf-8")
    except urllib.error.HTTPError as e:
        return e.read().decode("utf-8", "replace")
    except Exception as e:
        return "ERROR: %s" % e


def mysql_query(sql):
    """执行 SQL 并返回第一行，字段以 TAB 分隔。"""
    p = subprocess.run(MYSQL_CMD + ["-e", sql], capture_output=True)
    out = p.stdout.decode("utf-8", "replace").strip()
    return out.split("\t") if out else []


def main():
    print("=" * 52)
    print(" Jncrypt 真实环境验证 (MySQL 8.4)")
    print("=" * 52)

    # ---------- 1. 健康检查 ----------
    print("\n[1] 应用健康检查")
    health = http_get("/actuator/health")
    check("actuator health 为 UP", '"status":"UP"' in health, 'status=UP', health)

    # ---------- 2. 插入 ----------
    print("\n[2] POST /users 插入（业务层传明文）")
    payload = {
        "name": "张三丰",
        "mobile": "13812348000",
        "idCard": "110101199001011234",
        "email": "zhangsanfeng@example.com",
        "accountNo": "ACC-2024-0001",
    }
    resp = http_post("/users", payload)
    print("  响应: %s" % resp)
    try:
        created = json.loads(resp)
    except Exception:
        created = {}

    uid = created.get("id")
    check("返回体含自增主键 id", uid is not None, "有 id", str(uid))
    check("插入后原对象 idCard 仍为明文",
          created.get("idCard") == "110101199001011234",
          "110101199001011234", created.get("idCard"))
    check("插入后 mobile 仍为原值",
          created.get("mobile") == "13812348000",
          "13812348000", created.get("mobile"))

    if uid is None:
        print("\n  未拿到 id，后续断言无法进行")
        return summarize()

    # ---------- 3. 数据库真实存储 ----------
    print("\n[3] 直连 MySQL 查真实存储值")
    row = mysql_query(
        "SELECT id_card, email, mobile, account_no, name FROM t_user WHERE id=%d" % uid)
    if not row:
        check("能从数据库查到记录", False, "有记录", "无记录")
        return summarize()

    idcard_raw, email_raw, mobile_raw, account_raw = row[0], row[1], row[2], row[3]
    print("  id_card 长度: %d 字符（明文 18 字符）" % len(idcard_raw))
    print("  id_card 前 32 位: %s" % idcard_raw[:32])

    check("id_card 在库中是密文", idcard_raw.startswith("ENC$"), "ENC$ 开头", idcard_raw[:20])
    check("id_card 不含原始身份证号", "110101199001011234" not in idcard_raw)
    check("email 在库中是密文", email_raw.startswith("ENC$"), "ENC$ 开头", email_raw[:20])
    check("mobile 在库中是明文（脱敏不加密）", mobile_raw == "13812348000",
          "13812348000", mobile_raw)
    check("account_no 在库中是确定性密文", account_raw.startswith("ENC$"),
          "ENC$ 开头", account_raw[:20])

    # 密文膨胀实测：这是上线前必须关心的列宽问题
    if len(idcard_raw) > 18:
        print("  -> 密文膨胀 %.1fx，建表时列宽需按此预留" % (len(idcard_raw) / 18.0))

    # ---------- 4. 查询 ----------
    print("\n[4] GET /users/{id} 查询（应解密 + 脱敏）")
    one = http_get("/users/%d" % uid)
    print("  响应: %s" % one)
    got = json.loads(one) if one.startswith("{") else {}

    check("姓名脱敏", got.get("name") == "张**", "张**", got.get("name"))
    check("手机号脱敏", got.get("mobile") == "138****8000",
          "138****8000", got.get("mobile"))
    check("身份证解密后脱敏", got.get("idCard") == "110101********1234",
          "110101********1234", got.get("idCard"))
    check("不返回完整身份证", "110101199001011234" not in one)
    check("邮箱保留域名", got.get("email", "").endswith("@example.com"),
          "以 @example.com 结尾", got.get("email"))
    check("accountNo 解密为明文", got.get("accountNo") == "ACC-2024-0001",
          "ACC-2024-0001", got.get("accountNo"))

    # ---------- 5. 确定性等值查询 ----------
    print("\n[5] 确定性加密的等值查询（传明文账号）")
    q = http_get("/users/by-account?accountNo=" + urllib.parse.quote("ACC-2024-0001"))
    print("  响应: %s" % q)
    hit = json.loads(q) if q.startswith("{") else None
    check("按明文 accountNo 能查到记录", hit is not None and hit.get("id") == uid,
          "命中 id=%d" % uid, q)

    miss = http_get("/users/by-account?accountNo=NO-SUCH-ACC")
    check("不存在的账号查不到", miss.strip() in ("", "null"), "空", miss)

    # ---------- 6. 批量 ----------
    print("\n[6] 多次插入后列表查询")
    for i in (2, 3, 4):
        http_post("/users", {
            "name": "测试用户%d" % i,
            "mobile": "1390000000%d" % i,
            "idCard": "1101011990010100%02d" % i,
            "email": "u%d@example.com" % i,
            "accountNo": "ACC-2024-000%d" % i,
        })

    all_users = http_get("/users")
    try:
        lst = json.loads(all_users)
    except Exception:
        lst = []

    check("列表返回 4 条", len(lst) == 4, "4", str(len(lst)))
    check("列表中无任何完整身份证",
          "1101011990010100" not in all_users and "110101199001011234" not in all_users)
    check("列表中姓名均已脱敏",
          all("**" in u.get("name", "") or "*" in u.get("name", "") for u in lst),
          "全部含 *", str([u.get("name") for u in lst]))

    # ---------- 7. 一致性 ----------
    print("\n[7] 重复查询一致性（验证缓存未被污染）")
    a = http_get("/users/%d" % uid)
    b = http_get("/users/%d" % uid)
    check("两次查询结果一致", a == b, a, b)

    # ---------- 8. 明文残留检查 ----------
    print("\n[8] 全表密文覆盖检查")
    rows = mysql_query(
        "SELECT COUNT(*) FROM t_user WHERE id_card NOT LIKE 'ENC$%'")
    bad = int(rows[0]) if rows and rows[0].isdigit() else -1
    check("所有 id_card 均为密文", bad == 0, "0 条明文", "%d 条明文" % bad)

    rows2 = mysql_query(
        "SELECT COUNT(*) FROM t_user WHERE email NOT LIKE 'ENC$%'")
    bad2 = int(rows2[0]) if rows2 and rows2[0].isdigit() else -1
    check("所有 email 均为密文", bad2 == 0, "0 条明文", "%d 条明文" % bad2)

    return summarize()


def summarize():
    print("\n" + "=" * 52)
    total = len(passed) + len(failed)
    print(" 结果: %d/%d 通过, %d 失败" % (len(passed), total, len(failed)))
    if failed:
        print(" 失败项:")
        for f in failed:
            print("   - %s" % f)
    print("=" * 52)
    return 0 if not failed else 1


if __name__ == "__main__":
    sys.exit(main())
