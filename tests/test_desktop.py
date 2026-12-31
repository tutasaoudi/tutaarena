"""اختبارات المرحلة K: إطار تطبيقات سطح المكتب."""

import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "src"))

import pytest

from ampl.desktop import (Window, Widget, Event, DesktopApp,
                          DesktopError)


class TestWindow:
    def test_add_and_get(self):
        win = Window("نافذة")
        widget = Widget(kind="زر", label="زر")
        win.add(widget, "زر1")
        assert win.get("زر1") is widget
        assert len(win.widgets) == 1

    def test_duplicate_widget(self):
        win = Window("نافذة")
        win.add(Widget(kind="زر"), "زر1")
        with pytest.raises(DesktopError):
            win.add(Widget(kind="زر"), "زر1")

    def test_missing_widget(self):
        win = Window("نافذة")
        with pytest.raises(DesktopError):
            win.get("مفقود")

    def test_show_hide(self):
        win = Window("نافذة")
        assert not win.visible
        win.show()
        assert win.visible
        win.hide()
        assert not win.visible

    def test_click_with_callback(self):
        win = Window("نافذة")
        win.add(Widget(kind="زر"), "زر1")
        calls = []
        win.on("زر1", "click", lambda: calls.append(True))
        ev = win.click("زر1")
        assert ev.kind == "click"
        assert calls == [True]
        assert len(win.events) == 1

    def test_change_updates_value(self):
        win = Window("نافذة")
        win.add(Widget(kind="مربع_نص"), "مربع")
        win.change("مربع", "قيمة جديدة")
        assert win.get("مربع").value == "قيمة جديدة"

    def test_widget_to_dict(self):
        w = Widget(kind="صندوق_اختيار", label="خيار")
        d = w.to_dict()
        assert d["kind"] == "صندوق_اختيار"
        assert d["checked"] is False


class TestDesktopApp:
    def test_add_window(self):
        app = DesktopApp("تطبيق")
        win = Window("نافذة")
        app.add_window(win, "النافذة")
        assert app.window("النافذة") is win

    def test_missing_window(self):
        app = DesktopApp("تطبيق")
        with pytest.raises(DesktopError):
            app.window("مفقود")

    def test_show_and_stop(self):
        app = DesktopApp("تطبيق")
        app.add_window(Window("نافذة"), "نافذة")
        app.show()
        assert app.running
        app.stop()
        assert not app.running

    def test_event_count(self):
        app = DesktopApp("تطبيق")
        win = Window("نافذة")
        win.add(Widget(kind="زر"), "زر1")
        app.add_window(win, "نافذة")
        win.click("زر1")
        win.click("زر1")
        assert app.event_count() == 2


class TestStdlibDesktop:
    def test_stdlib_functions(self):
        from ampl.stdlib import desktop_std
        app = desktop_std.تطبيق("تطبيق اختبار")
        win = desktop_std.نافذة(app, "نافذة", 640, 480)
        w = desktop_std.إضافة_عنصر(win, "زر", "زر1")
        assert w.kind == "زر"
        assert len(app.windows) == 1

    def test_stdlib_show(self):
        from ampl.stdlib import desktop_std
        app = desktop_std.تطبيق("تطبيق")
        msg = desktop_std.إظهار(app)
        assert "تم إظهار" in msg
        assert app.running

    def test_stdlib_stop(self):
        from ampl.stdlib import desktop_std
        app = desktop_std.تطبيق("تطبيق")
        msg = desktop_std.إيقاف(app)
        assert "تم إيقاف" in msg


class TestAndroidStdlib:
    def test_android_functions(self):
        from ampl.stdlib import android_std
        from ampl.android.emulator import AndroidDevice
        device = AndroidDevice(manifest_package="com.example.app")
        device.register_activity("MainActivity")
        msg = android_std.نشاط(device, "MainActivity")
        assert "تم تشغيل النشاط" in msg
        android_std.إضافة_عرض(device, "زر")
        assert "زر" in android_std.الحصول_على_العناصر(device)
        perm = android_std.طلب_إذن(device, "INTERNET")
        assert perm
