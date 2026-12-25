"""Smoke test an installed offline demo APK on an explicitly selected Android emulator.

Requires --reset-demo: clears ONLY the disposable emulator's offline demo app.
The default covers student flows; --full adds settings, exports and re-binding.
Evidence is UI-visible output, not a substitute for testing signed live builds.
"""
import argparse
from datetime import datetime, timedelta, timezone
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import uuid
import xml.etree.ElementTree as ET

PACKAGE = "com.hebeu.jw.demo"


def find_adb():
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        default = Path.home() / "AppData" / "Local" / "Android" / "Sdk"
        if default.is_dir():
            sdk = str(default)
    if sdk:
        return str(Path(sdk) / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb"))
    return "adb"


ADB = find_adb()
ARTIFACTS = Path(__file__).resolve().parent.parent / ".artifacts"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial", help="emulator-5554")
    parser.add_argument("--reset-demo", action="store_true", required=True,
                        help="Allow clearing com.hebeu.jw.demo on this disposable test emulator")
    parser.add_argument("--full", action="store_true", help="Include course edits/export, settings and re-binding")
    parser.add_argument("--section", choices=("all", "academic", "services", "settings", "pet", "assistant", "desk", "changes"), default="all",
                        help="Run one self-contained group with a fresh demo; settings includes the extended checks")
    parser.add_argument("--private-pet-art", action="store_true", help="Test the local derivative-only Live2D demo pack")
    parser.add_argument("--evidence", action="store_true", help="Save synthetic demo screenshots to .artifacts (never a live app)")
    args = parser.parse_args()
    serial = args.serial
    if not re.fullmatch(r"emulator-\d+", serial):
        parser.error("Use a test emulator serial.")

    def shell(*args):
        return subprocess.run(
            [ADB, "-s", serial, "shell", *args], check=True, timeout=90,
            stdout=subprocess.PIPE, encoding="utf-8", errors="replace",
        ).stdout

    def shell_soft(*args):
        return subprocess.run(
            [ADB, "-s", serial, "shell", *args], timeout=90,
            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, encoding="utf-8", errors="replace",
        ).stdout

    def raw_nodes():
        # 单次 exec-out 直接取回 XML，比 dump 到文件再 cat 少两次 adb 往返
        try:
            result = subprocess.run(
                [ADB, "-s", serial, "exec-out", "uiautomator", "dump", "/dev/tty"],
                timeout=30, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                encoding="utf-8", errors="replace",
            )
            if result.returncode and ("not found" in result.stderr.lower() or "offline" in result.stderr.lower()):
                raise RuntimeError(f"Test emulator {serial} disconnected: {result.stderr.strip()}")
            dump = result.stdout
        except subprocess.TimeoutExpired:
            return []
        if "</hierarchy>" not in dump:
            # Some emulator images report success for /dev/tty while writing no XML.
            path = "/data/local/tmp/hue-offline-demo-ui.xml"
            shell_soft("rm", "-f", path)
            shell_soft("uiautomator", "dump", path)
            dump = shell_soft("cat", path)
            if "</hierarchy>" not in dump:
                return []
        start = dump.find("<?xml")
        if start >= 0:
            dump = dump[start:]
        root = ET.fromstring(dump.split("</hierarchy>")[0] + "</hierarchy>")
        return list(root.iter("node"))

    def dump_nodes():
        nodes = raw_nodes()
        # Android 全屏沉浸确认框（"Viewing full screen / Got it"）属于系统包，先关掉
        for n in nodes:
            if n.get("package") == "android" and (n.get("text") or "") in ("Got it", "知道了"):
                left, top, right, bottom = map(int, re.findall(r"\d+", n.attrib["bounds"]))
                shell("input", "tap", str((left + right) // 2), str((top + bottom) // 2))
                time.sleep(0.6)
                return [x for x in raw_nodes() if x.get("package") == PACKAGE]
        return [n for n in nodes if n.get("package") == PACKAGE]

    def screenshot(name):
        if not args.evidence:
            return
        focus = [l for l in shell_soft("dumpsys", "window").splitlines() if "mCurrentFocus=" in l]
        if not focus or PACKAGE + "/" not in focus[0]:
            return
        image = subprocess.run([ADB, "-s", serial, "exec-out", "screencap", "-p"],
                               stdout=subprocess.PIPE, check=True, timeout=20).stdout
        if image[:8] != bytes.fromhex("89504e470d0a1a0a"):
            raise RuntimeError("Could not capture synthetic demo screenshot")
        ARTIFACTS.mkdir(exist_ok=True)
        (ARTIFACTS / ("demo-" + name + ".png")).write_bytes(image)

    def dump_artifacts(name):
        try:
            screenshot(name)
            ARTIFACTS.mkdir(exist_ok=True)
            path = f"/data/local/tmp/hg-smoke-fail-{uuid.uuid4().hex}.xml"
            shell_soft("uiautomator", "dump", path)
            dump = shell_soft("cat", path)
            (ARTIFACTS / f"{name}.xml").write_text(dump, encoding="utf-8")
            shell_soft("rm", "-f", path)
            texts = sorted({(n.get("text") or n.get("content-desc") or "") for n in dump_nodes()} - {""})
            (ARTIFACTS / f"{name}.txt").write_text("\n".join(texts), encoding="utf-8")
        except Exception as exc:  # noqa: BLE001
            print(f"could not save failure dump: {exc}", flush=True)

    def matches(node, label, partial=False):
        values = [node.get("text") or "", node.get("content-desc") or ""]
        if partial:
            return any(label in v for v in values)
        return any(label == fragment.strip() for v in values for fragment in re.split(r"[,，\n]", v))

    def find_all(label, timeout=30, partial=False):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            time.sleep(0.8)
            found = [n for n in dump_nodes() if matches(n, label, partial)]
            if found:
                return found
        dump_artifacts("smoke-fail-" + re.sub(r"[^\w.-]+", "_", label)[:30])
        raise RuntimeError(f"Demo control not found: {label}")

    def find(label, timeout=60):
        return find_all(label, timeout)[0]

    def find_partial(label, timeout=60):
        return find_all(label, timeout, partial=True)[0]

    def center(node):
        left, top, right, bottom = map(int, re.findall(r"\d+", node.attrib["bounds"]))
        return (left + right) // 2, (top + bottom) // 2

    def tap_node(node, label):
        x, y = center(node)
        shell("input", "tap", str(x), str(y))
        print(f"OK {label}", flush=True)
        time.sleep(0.7)

    def tap(label, timeout=60):
        tap_node(find(label, timeout), label)

    def tap_partial(label, timeout=60):
        tap_node(find_partial(label, timeout), label)

    def tap_last(label, timeout=60):
        tap_node(find_all(label, timeout)[-1], label + " (last)")

    def tap_nth(label, index, timeout=60):
        tap_node(find_all(label, timeout)[index], f"{label} #{index}")

    def display_size():
        out = shell("wm", "size")
        match = re.search(r"Override size: (\d+)x(\d+)", out) or re.search(r"Physical size: (\d+)x(\d+)", out)
        return int(match.group(1)), int(match.group(2))

    def tap_tab(label):
        width, height = display_size()
        deadline = time.monotonic() + 30
        while time.monotonic() < deadline:
            time.sleep(0.5)
            for node in dump_nodes():
                if matches(node, label):
                    x, y = center(node)
                    if y > height * 0.80 or (width > height and x < width * 0.15):
                        tap_node(node, f"tab {label}")
                        return
        dump_artifacts("smoke-fail-tab-" + label)
        raise RuntimeError(f"Bottom tab not found: {label}")

    def scroll_down():
        width, height = display_size()
        shell("input", "swipe", str(width // 2), str(int(height * 0.78)), str(width // 2), str(int(height * 0.32)), "350")
        time.sleep(0.7)

    def scroll_up():
        width, height = display_size()
        shell("input", "swipe", str(width // 2), str(int(height * 0.32)), str(width // 2), str(int(height * 0.78)), "350")
        time.sleep(0.7)

    def scroll_to(label, timeout=40, partial=False):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            found = [n for n in dump_nodes() if matches(n, label, partial)]
            if found:
                return found[0]
            scroll_down()
        dump_artifacts("smoke-fail-scroll-" + re.sub(r"[^\w.-]+", "_", label)[:30])
        raise RuntimeError(f"Demo control not found after scrolling: {label}")

    def scroll_top():
        width, height = display_size()
        for _ in range(5):
            shell("input", "swipe", str(width // 2), str(int(height * 0.30)), str(width // 2), str(int(height * 0.82)), "200")
        time.sleep(0.6)

    def back():
        shell("input", "keyevent", "BACK")
        time.sleep(0.6)

    def wait_external_then_back(timeout=30):
        """Wait until another package (share sheet) takes focus, then press back."""
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            out = shell_soft("dumpsys", "window")
            focus = [line for line in out.splitlines() if "mCurrentFocus" in line]
            if focus and PACKAGE not in focus[0]:
                time.sleep(0.8)
                back()
                time.sleep(0.8)
                return True
            time.sleep(0.6)
        return False

    def type_text(text):
        shell("input", "text", text.replace(" ", "%s"))
        time.sleep(0.5)

    def tap_field(index, label="field"):
        """Locate editable fields by their Android accessibility role inside the demo form."""
        deadline = time.monotonic() + 20
        while time.monotonic() < deadline:
            time.sleep(0.4)
            fields = [n for n in dump_nodes() if "EditText" in (n.get("class") or "")]
            if len(fields) > index:
                tap_node(fields[index], f"{label} #{index}")
                return
        dump_artifacts("smoke-fail-field")
        raise RuntimeError(f"Text field #{index} not found")

    def check(condition, message):
        if not condition:
            dump_artifacts("smoke-fail-check")
            raise RuntimeError(message)
        print(f"OK check: {message}", flush=True)

    def open_row(label, partial=False):
        tap_node(scroll_to(label, partial=partial), label)

    def search_for(query):
        # Browse exact entries: emulator keyboards do not reliably support Chinese adb input.
        tap_tab("今日")
        scroll_top()
        tap("搜索")
        find("服务目录")
        # Avoid tapping a partly visible item in the long unfiltered directory.
        if query == "宿舍用电":
            tap("校园")
        open_row(query)
        if query == "宿舍用电":
            find("宿舍用电 · 空调")

    def back_to_directory():
        back()
        find("服务目录")
        back()

    def force_stop_and_open():
        shell("am", "force-stop", PACKAGE)
        output = shell("am", "start", "-W", "-n", PACKAGE + "/com.hebeu.jw.MainActivity")
        check("Status: ok" in output, "冷启动进入 Activity")
        print(output.strip(), flush=True)  # launch timing is evidence, not a universal threshold

    pkg = shell("dumpsys", "package", PACKAGE)
    if ("Package [" + PACKAGE + "]") not in pkg or "android.permission.INTERNET" in pkg:
        raise RuntimeError("Install the offline demo APK first; refusing to reset this package.")
    if "Success" not in shell("pm", "clear", PACKAGE):
        raise RuntimeError("Could not reset disposable demo app.")
    force_stop_and_open()

    def make_homework():
        open_row("记作业")
        find("记作业 / 新增待办")
        tap_field(0, "作业标题")
        type_text("Lab report 2")
        tap("保存")

    if args.section == "changes":
        def history():
            tap_tab("学习")
            open_row("教务变化")
            find_partial("离线演示")

        history()
        find("暂无可确认的变化")
        open_row("模拟教室调整")
        scroll_top()
        find_partial("换到B305")
        back()
        tap_tab("今日")
        scroll_top()
        open_row("上次成功同步后发现")
        find("原记录")
        find("示例教室1")
        find("B305")
        screenshot("changes-official-room-detail")
        back()
        scroll_top()
        find("已读记录")
        before = [n for n in dump_nodes() if matches(n, "换到B305", partial=True)]
        check(len(before) == 1, "首次查看后只保留一次已读教室变更")
        force_stop_and_open()
        history()
        find("已读记录")
        find_partial("换到B305")
        check(not any(matches(n, "1 条未读") for n in dump_nodes()), "相同课表冷启动不会产生新未读")
        open_row("模拟教室调整")
        scroll_top()
        find("1 条未读")
        find_partial("换到示例教室1")
        find_partial("换到B305")
        screenshot("changes-reverted-room")
        print("Offline changes: baseline, new room, home-detail-read, cold restart deduplication and reversion passed.")
        return

    if args.section in ("assistant", "desk"):
        # Guards above restrict even the clear/launch step to an explicitly named offline demo emulator.
        deadline = time.monotonic() + 45
        while True:
            nodes = dump_nodes()
            cat = next((n for n in nodes if matches(n, " · 单击互动", True)), None)
            fallback = next((n for n in nodes if matches(n, "智能助手")), None)
            if cat is not None:
                x, y = center(cat)
                shell("cmd", "input", "tap", str(x), str(y), ";", "sleep", "0.08", ";",
                      "cmd", "input", "tap", str(x), str(y))
                break
            if fallback is not None:
                tap_node(fallback, "隐藏伙伴后的助手入口")
                break
            if time.monotonic() >= deadline:
                raise RuntimeError("Offline demo home has neither a companion nor its assistant fallback")
            time.sleep(.5)
        find("AI 助手")
        find("离线演示")
        if args.section == "desk":
            screenshot("ai9-home")
            tap("工具")
            tap("最近对话")
            tap("开启本机历史")
            tap("关闭")
            open_row("规划明天")
            find("采用计划")
            screenshot("ai9-plan")
            tap("采用计划")
            find("核对待办")
            screenshot("ai9-preview")
            tap("关闭")
            tap("工具")
            tap("最近对话")
            tap("新建对话")
            open_row("学业分析")
            find_partial("官方累计绩点")
            screenshot("ai9-grades")
            tap("工具")
            tap("最近对话")
            tap("帮我规划一下明天")
            find_partial("历史记录")
            tap("重新规划")
            find("采用计划")
            tap("清空")
            open_row("识别通知")
            tap_field(0)
            day = (datetime.fromtimestamp(int(shell("date", "+%s").strip()), timezone(timedelta(hours=8))) +
                   timedelta(days=2)).strftime("%Y-%m-%d")
            type_text(day + " 15:00 LabNotice")
            if "mInputShown=true" in shell("dumpsys", "input_method"):
                back()
            tap("提取并预览")
            find("核对待办")
            open_row("确认添加 1 项")
            find_partial("已保存 1 项")
            screenshot("ai9-saved")
            tap("关闭")
            open_row("课程知识库")
            tap_field(0)
            type_text("Physics")
            tap_field(1)
            type_text("Momentum=mass times velocity")
            open_row("保存并复习")
            tap_partial("原文填空自测")
            tap_field(0)
            type_text("Momentum")
            open_row("核对原文")
            find_partial("原文匹配 1 / 1")
            screenshot("ai9-drill")
            print("Study desk smoke passed.")
            return
        open_row("近期考试")
        open_row("查看详情")
        find("回答详情")
        screenshot("assistant-evidence")
        tap("关闭")
        find("AI 助手")
        tap("清空")
        open_row("记日程")
        # Choosing a template must not send or save a fake example.
        check(not any(matches(n, "确认添加") for n in dump_nodes()), "选择模板不会发送、创建或保存日程")
        # Use device time in school zone, not the host clock; adb input text supports ASCII.
        day = (datetime.fromtimestamp(int(shell("date", "+%s").strip()), timezone(timedelta(hours=8))) +
               timedelta(days=2)).strftime("%Y-%m-%d")
        type_text(day + " 15:00 AssistantSmoke")
        tap("发送")
        find("确认添加")
        screenshot("assistant-draft")
        tap("取消")
        open_row("查看详情")
        find_partial("已取消，未写入")
        tap("关闭")
        tap("清空")
        scroll_top()
        screenshot("assistant-start")
        print("Offline assistant: home entry, source, editable template, preview and cancellation passed.")
        return

    if args.section == "pet":
        def pet_prefs():
            # The package check above restricts this to a disposable offline demo.
            prefs = ET.fromstring(shell("run-as", PACKAGE, "cat", "shared_prefs/jw_prefs.xml"))
            return {n.attrib["name"]: n.attrib.get("value", n.text) for n in prefs
                    if n.attrib.get("name", "").startswith("campus_pet_")}

        def double_tap_pet(label):
            x, y = center(find_partial(label))
            shell("cmd", "input", "tap", str(x), str(y), ";", "sleep", "0.08", ";", "cmd", "input", "tap", str(x), str(y))
            time.sleep(0.8)

        cat_name = "小河" if args.private_pet_art else "小河"
        bear_name = "团团" if args.private_pet_art else "团团"
        cat_species = "白猫" if args.private_pet_art else "橘猫"
        def home_label(name):
            return f"校园搭子 {name} · 单击互动"
        def assistant_label(name):
            return f"校园搭子 {name} · 点击互动"
        cat_home, cat_ai = home_label(cat_name), assistant_label(cat_name)
        bear_home, bear_ai = home_label(bear_name), assistant_label(bear_name)
        rabbit_home, rabbit_ai = home_label("云朵"), assistant_label("云朵")

        find_partial(cat_home)
        check(not any(matches(n, label) for n in dump_nodes() for label in ("AI 助手", "智能助手")), "No duplicate assistant button on the home header")
        screenshot("pet3d-home-cat")
        # Exercise actual hit testing: a drag must move the animal, not open AI, scroll or count as a tap.
        x, y = center(find_partial(cat_home))
        shell("input", "swipe", str(x), str(y), str(x + 110), str(y - 100), "240")
        x2, y2 = center(find_partial(cat_home))
        check(x2 > x and y2 < y, "拖动同时改变横纵坐标")
        check(pet_prefs().get("campus_pet_interactions", "0") == "0", "拖动没有额外互动")
        force_stop_and_open()
        check(center(find_partial(cat_home)) == (x2, y2), "重启保留位置")
        shell("input", "swipe", str(x2), str(y2), str(x2), str(y2), "900")
        find("管理校园搭子")
        tap("复位")
        tap("清空昵称")
        tap_field(0, "编辑宠物昵称")
        type_text("Mochi")
        tap("保存昵称")
        check(center(find_partial(home_label("Mochi"))) == (x,y), "复位恢复原坐标")
        double_tap_pet(home_label("Mochi"))
        find_partial(assistant_label("Mochi"))
        tap("换伙伴")
        tap("改名与首页位置")
        tap_partial("使用默认名字")
        tap("保存昵称")
        find_partial(cat_ai)
        back()
        find_partial(cat_home)
        tap_partial(cat_home)
        check(pet_prefs().get("campus_pet_interactions") == "1", "单次点击只记录一次")
        double_tap_pet(cat_home)
        find("AI 助手")
        find_partial(cat_ai)
        check(pet_prefs().get("campus_pet_interactions") == "1", "双击进入 AI 而不额外记互动")
        screenshot("pet3d-ai-cat")

        tap("换伙伴")
        find("选择校园搭子")
        if not args.private_pet_art:
            tap_partial("云朵 · 布偶猫")
            find_partial(rabbit_ai)
            check(pet_prefs().get("campus_pet_kind") == "RABBIT", "选择布偶猫保存到本机")
            screenshot("pet3d-ai-rabbit")
            back()
            find_partial(rabbit_home)
            screenshot("pet3d-home-rabbit")

            double_tap_pet(rabbit_home)
            find_partial(rabbit_ai)
            tap("换伙伴")
        tap_partial(f"{bear_name} · 小黑猫")
        find_partial(bear_ai)
        screenshot("pet3d-ai-bear")
        back()
        find_partial(bear_home)
        screenshot("pet3d-home-bear")
        force_stop_and_open()
        find_partial(bear_home)
        check(pet_prefs().get("campus_pet_kind") == "BEAR", "重启仍保留同一伙伴")
        check(pet_prefs().get("campus_pet_interactions") == "1", "重启仍保留互动次数")

        double_tap_pet(bear_home)
        find_partial(bear_ai)
        tap("换伙伴")
        tap("隐藏校园搭子")
        find("选择校园搭子")
        back()
        check(not any(matches(n, f"校园搭子 {bear_name}", True) for n in dump_nodes()), "隐藏后首页没有宠物")
        tap("智能助手")
        tap("选择校园搭子")
        tap_partial(f"{cat_name} · {cat_species}")
        find_partial(cat_ai)
        back()
        find_partial(cat_home)

        tap_tab("我的")
        scroll_top()
        open_row("主题与材质")
        find("液态玻璃动效")
        tap("深色")
        back()
        tap_tab("今日")
        scroll_top()
        find_partial(cat_home)
        screenshot("pet3d-home-dark")
        tap_tab("我的")
        scroll_top()
        open_row("主题与材质")
        tap("跟随系统")
        back()
        tap_tab("今日")
        scroll_top()
        find_partial(cat_home)
        screenshot("pet3d-home-restored")

    if args.section in ("all", "academic"):
        # 今日：应用内每次选平台；不要期待系统磁贴的“用上次选择”。
        open_row("取件平台")
        find("选择取件平台")
        tap("菜鸟身份码")
        open_row("取件平台")
        find("选择取件平台")
        tap("取消")
        make_homework()
        # 学习首页、成绩与学业情况应显示同一个演示累计绩点。精度不再硬编码为两位小数。
        tap_tab("学习")
        find("演示绩点")
        screenshot("study")
        deadline = time.monotonic() + 30
        shown_gpa = None
        while time.monotonic() < deadline:
            for node in dump_nodes():
                text = node.get("text") or ""
                if re.fullmatch(r"[0-5]\.\d+", text) and abs(float(text) - 3.56) <= 0.005:
                    shown_gpa = text
                    break
            if shown_gpa is not None:
                break
            time.sleep(0.8)
        check(shown_gpa is not None, "学习页显示演示累计绩点")
        tap("演示绩点")
        find(shown_gpa)
        find("加权均分")
        screenshot("grades")
        back()
        scroll_top()
        open_row("学业情况")
        find("演示平均学分绩点")
        find(shown_gpa)
        back()
        scroll_top()
        open_row("作业待办")
        open_row("Lab report 2")
        find("编辑待办")
        tap("取消")
        # 重置后仅新增的 Lab report 2 无截止日期；另外两条示例作业各有日期。
        find("Lab report 2")
        find_partial("无截止时间 · 作业")
        back()

        print("CHECKPOINT home, homework, grades and academic progress passed", flush=True)
    elif args.section == "settings":
        # The logout/login assertion at the end checks survival of this local homework.
        make_homework()

    if args.section in ("all", "services"):
        # Public build delegates to the official application; offline Demo never opens an external service.
        tap_tab("校园")
        open_row("打开易校园 ↗")
        find("我的快递")
        screenshot("campus-services")

        # 快递：独立页面和平台选择器是不同流程。
        open_row("我的快递")
        open_row("淘宝待取 / 代取")
        find_partial("演示版：模拟打开")
        tap("知道了")
        open_row("连接我的快递")
        find("连接我的快递（演示）")
        tap("同意并连接")
        open_row("03-12-086")
        find("取件码")
        screenshot("parcel")
        tap("关闭")
        back()
        scroll_to("本机已记 3 条", partial=True)

        # 用电与搜索从入口走到详情；天气未上线，不应成为可点的校园常驻项。
        search_for("宿舍用电")
        scroll_to("12.6 元", partial=True)
        screenshot("power")
        back_to_directory()
        tap_tab("校园")
        open_row("空闲教室")
        find("空闲教室")
        back()
        print("CHECKPOINT card, parcels, power and rooms passed", flush=True)

    if args.section in ("all", "settings"):
        tap_tab("课表")
        tap("校历")
        scroll_to("月视图")
        back()
        find("第 12 周")
        tap("下一周")
        find("第 13 周")
        tap("上一周")
        find("第 12 周")

        if args.full or args.section == "settings":
            # 停课后可撤销；日期使用 demo 的教学周，不按电脑今天猜具体科目。
            tap("添加补课")
            find("取消")
            tap("取消")
            initial = dump_nodes()
            tap("列表" if any(matches(n, "列表") for n in initial) else "列")
            open_row("高等数学A(1)")
            find("记作业")
            tap("停课")
            find("停课本次？")
            tap("确认停课")
            scroll_top()
            open_row("项本地调整生效中", partial=True)
            find("调整记录")
            tap("撤销")
            tap("关闭")
            scroll_top()
            tap("更多")
            tap("导出日历（.ics）")
            check(wait_external_then_back(), "实际打开系统分享面板")
            tap_tab("我的")
            for entry, visible in [
                ("课表外观", "课表显示方式"), ("课前提醒", "上课提醒"),
                ("桌面组件", "今日课表"), ("缓存管理", "本地缓存"),
                ("使用帮助与隐私说明", "隐私与权限"),
            ]:
                scroll_top()
                open_row(entry)
                scroll_to(visible)
                back()
            scroll_top()
            open_row("主题与材质")
            tap("深色")
            screenshot("theme-dark")
            back()
            scroll_to("深色 · 半透明")
            open_row("主题与材质")
            tap("跟随系统")
            back()
            # 发布前：无更新源的离线演示必须明确不可联网，反馈不得假装发送。
            scroll_top()
            open_row("关于")
            scroll_to("学生独立开发 · 非官方校园工具")
            screenshot("about")
            open_row("软件许可")
            find("版权声明")
            find("第三方软件与素材声明")
            tap("应用许可证（GPL-3.0-only）")
            find_partial("GNU GENERAL PUBLIC LICENSE")
            tap("关闭")
            scroll_top()
            open_row("检查更新")
            find("更新服务未配置")
            find_partial("演示版不联网")
            tap("知道了")
            back()
            scroll_top()
            open_row("问题反馈")
            find_partial("演示模式不联网")
            find("复制反馈内容")
            tap("取消")
            scroll_top()
            open_row("首页布局")
            scroll_to("模块顺序与显示")
            open_row("恢复默认")
            find("恢复默认布局？")
            tap("取消")
            back()
            search_for("校历")
            scroll_to("月视图")
            back_to_directory()
            search_for("宿舍用电")
            open_row("更换宿舍")
            find("选择宿舍")
            for label in ("1社区", "A楼", "1层", "102"):
                tap(label)
            tap("绑定并自动获取")
            find("更换宿舍并清除旧记录？")
            tap("确认更换并清除")
            scroll_top()
            scroll_to("23.45 元", partial=True)
            back_to_directory()
            # 不假定清缓存、退出账号、卸载是相同操作；只验证从用户入口登出/重新登录。
            tap_tab("我的")
            scroll_top()
            open_row("教务账号")
            open_row("退出登录")
            tap_last("退出登录")
            find("进入演示")
            tap("进入演示")
            tap_tab("学习")
            open_row("作业待办")
            scroll_to("Lab report 2")

    mode = args.section if args.section != "all" else ("full" if args.full else "core")
    print(f"Demo smoke passed ({mode}).", flush=True)


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(f"FAILED: {exc}", file=sys.stderr, flush=True)
        sys.exit(1)
