"""اختبارات المرحلة L: أنظمة التشغيل (ذاكرة، مقاطعات، أجهزة، نواة)."""

import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "src"))

import pytest

from ampl.os.memory import (PhysicalMemory, MMU, MemoryMappedIO,
                            MemoryError_os, PAGE_SIZE, P_READ, P_WRITE,
                            P_EXEC)
from ampl.os.interrupts import (InterruptVector, InterruptController,
                                Interrupt, InterruptError)
from ampl.os.devices import (Device, Driver, DeviceRegistry, IOPorts,
                             DeviceError)
from ampl.os.kernel import Kernel, Task, KernelError
from ampl.os.build import build_os_image, load_os_image, OsImageError
from ampl.os.runner import BareMetalRunner, RunnerError


class TestPhysicalMemory:
    def test_read_write(self):
        pm = PhysicalMemory(1)
        pm.write_byte(0x100, 0x41)
        assert pm.read_byte(0x100) == 0x41

    def test_out_of_bounds(self):
        pm = PhysicalMemory(1)
        with pytest.raises(MemoryError_os):
            pm.read_byte(pm.size + 1)

    def test_allocate_page(self):
        pm = PhysicalMemory(1)
        addr = pm.allocate_page()
        assert addr == 0
        addr2 = pm.allocate_page()
        assert addr2 == PAGE_SIZE

    def test_read_write_block(self):
        pm = PhysicalMemory(1)
        pm.write(0x10, b"abcd")
        assert pm.read(0x10, 4) == b"abcd"


class TestMMU:
    def test_translate(self):
        pm = PhysicalMemory(1)
        mmu = MMU(pm)
        mmu.use_table(1)
        phys = pm.allocate_page()
        mmu.map(1, 0x1000, phys, P_READ | P_WRITE)
        assert mmu.translate(0x1000) == 0x0
        assert mmu.translate(0x1005) == 0x5

    def test_page_fault(self):
        pm = PhysicalMemory(1)
        mmu = MMU(pm)
        mmu.use_table(1)
        with pytest.raises(MemoryError_os):
            mmu.translate(0x1000)
        assert mmu.faults == [0x1000]

    def test_write_protection(self):
        pm = PhysicalMemory(1)
        mmu = MMU(pm)
        mmu.use_table(1)
        phys = pm.allocate_page()
        mmu.map(1, 0x1000, phys, P_READ)  # قراءة فقط
        assert mmu.translate(0x1000) == 0x0
        with pytest.raises(MemoryError_os):
            mmu.translate(0x1000, write=True)

    def test_read_write_virtual(self):
        pm = PhysicalMemory(1)
        mmu = MMU(pm)
        mmu.use_table(1)
        mmu.map(1, 0x1000, pm.allocate_page(), P_READ | P_WRITE)
        mmu.write(0x1000, b"hello")
        assert mmu.read(0x1000, 5) == b"hello"

    def test_bigint_address(self):
        """BigInt (من AMPL) كعنوان."""
        from ampl.mathcore.exact import BigInt
        pm = PhysicalMemory(1)
        mmu = MMU(pm)
        mmu.use_table(1)
        mmu.map(1, 0x1000, pm.allocate_page(), 3)
        assert mmu.translate(BigInt(0x1000)) == 0x0


class TestMMIO:
    def test_read_write(self):
        mmio = MemoryMappedIO(0x10000, 0x100)
        mmio.write(0x10005, 0xAB)
        assert mmio.read(0x10005) == 0xAB

    def test_out_of_range(self):
        mmio = MemoryMappedIO(0x10000, 0x100)
        with pytest.raises(MemoryError_os):
            mmio.read(0x20000)

    def test_regs(self):
        mmio = MemoryMappedIO(0x10000, 0x100)
        mmio.write_reg(0x4, 0x42)
        assert mmio.read_reg(0x4) == 0x42


class TestInterrupts:
    def test_register_dispatch(self):
        vec = InterruptVector()
        received = []
        vec.register(10, lambda i: received.append(i.number), "kbd")
        ctrl = InterruptController(vec)
        ctrl.raise_interrupt(10, "kbd")
        assert received == [10]

    def test_no_handler(self):
        vec = InterruptVector()
        ctrl = InterruptController(vec)
        intr = ctrl.raise_interrupt(99)
        assert intr is not None
        assert not vec.dispatch(intr)

    def test_disable(self):
        vec = InterruptVector()
        hits = []
        vec.register(5, lambda i: hits.append(i.number))
        ctrl = InterruptController(vec)
        ctrl.disable()
        ctrl.raise_interrupt(5)
        assert hits == []
        ctrl.enable()
        ctrl.raise_interrupt(5)
        assert hits == [5]

    def test_pending_injection(self):
        vec = InterruptVector()
        hits = []
        vec.register(7, lambda i: hits.append(i.number))
        ctrl = InterruptController(vec)
        ctrl.disable_source(7)
        ctrl.raise_interrupt(7)
        assert hits == []
        assert len(ctrl.pending) == 1
        ctrl.enable_source(7)
        assert ctrl.inject_pending() == 1
        assert hits == [7]

    def test_invalid_number(self):
        vec = InterruptVector(size=16)
        with pytest.raises(InterruptError):
            vec.register(99, lambda i: None)


class TestDevices:
    def test_discover_and_driver(self):
        reg = DeviceRegistry()
        dev = reg.discover("tty0", kind="منفذ", mmio_size=0x40)
        driver = Driver("tty0_driver", dev)
        driver.init()
        driver.write(0x10, 0xFF)
        assert dev.mmio.read_reg(0x10) == 0xFF

    def test_uninitialized_driver(self):
        reg = DeviceRegistry()
        dev = reg.discover("sda", kind="تخزين")
        driver = Driver("sda_drv", dev)
        with pytest.raises(DeviceError):
            driver.read()

    def test_get_missing(self):
        reg = DeviceRegistry()
        with pytest.raises(DeviceError):
            reg.get_device("غير_موجود")

    def test_enumerate(self):
        reg = DeviceRegistry()
        reg.discover("dev1")
        reg.discover("dev2", kind="شبكة")
        infos = reg.enumerate()
        assert len(infos) == 2
        assert infos[0]["name"] == "dev1"

    def test_io_ports(self):
        io = IOPorts()
        io.write(0x20, 0x5A)
        assert io.read(0x20) == 0x5A


class TestKernel:
    def test_boot(self):
        k = Kernel()
        k.boot()
        assert k.booted

    def test_create_task(self):
        k = Kernel()
        k.boot()
        task = k.create_task("main")
        assert task.pid == 1
        assert task.status == "جاهز"

    def test_load_driver(self):
        k = Kernel()
        k.boot()
        driver = k.load_driver("uart0", "uart0", kind="منفذ")
        assert driver.initialized
        assert "uart0" in k.devices.devices

    def test_syscalls(self):
        k = Kernel()
        k.boot()
        task = k.create_task("main")
        k.run_task(task)
        # كتابة وقراءة عبر syscall
        k.mmu.use_table(task.pid)
        phys = k.physical.allocate_page()
        k.mmu.map(task.pid, 0x1000, phys, 3)
        n = k.syscall(task, 2, 0x1000, b"syscall")
        assert n == 7
        data = k.syscall(task, 3, 0x1000, 7)
        assert data == b"syscall"

    def test_interrupt(self):
        k = Kernel()
        k.boot()
        hits = []
        k.interrupts.vector.register(3, lambda i: hits.append(i.number))
        k.handle_interrupt(3, "timer")
        assert hits == [3]

    def test_stats(self):
        k = Kernel()
        k.boot()
        k.create_task("t")
        stats = k.stats()
        assert stats["booted"]
        assert stats["tasks"] == 1
        assert "page_faults" in stats


class TestOsImage:
    def test_build_and_load(self, tmp_path):
        source = 'عرض "نواة"\n'
        path = str(tmp_path / "k.osimg")
        image = build_os_image(source, output_path=path, name="nucleus")
        assert os.path.exists(path)
        assert image.size_bytes > 0
        loaded = load_os_image(path)
        assert loaded["header"]["name"] == "nucleus"
        assert "bytecode" in loaded["code"]

    def test_build_invalid(self, tmp_path):
        path = str(tmp_path / "k.osimg")
        with pytest.raises(OsImageError):
            build_os_image('عرض متغير_غير_معروف\n',
                           output_path=path)

    def test_load_invalid(self, tmp_path):
        path = str(tmp_path / "bad.osimg")
        with open(path, "wb") as f:
            f.write(b"not an image")
        with pytest.raises(OsImageError):
            load_os_image(path)


class TestBareMetalRunner:
    def test_run_source(self):
        source = (
            'تعريف عنوان_مادي = تخصيص_صفحة_مادية(النواة)\n'
            'تعريف ر = ربط_صفحة(الذاكرة, 0x1000, عنوان_مادي)\n'
            'تعريف ن = كتابة_ذاكرة(الذاكرة, 0x1000, "os")\n'
            'عرض ر\n'
        )
        runner = BareMetalRunner()
        result = runner.run_source(source)
        assert result.kernel.booted
        assert "تم ربط" in str(result.output)
        assert result.stats["tasks"] >= 1

    def test_run_image(self, tmp_path):
        path = str(tmp_path / "k.osimg")
        build_os_image('عرض "ok"\n', output_path=path)
        runner = BareMetalRunner()
        result = runner.run_image(path)
        assert result.output == ["ok"]

    def test_run_invalid_image(self, tmp_path):
        path = str(tmp_path / "bad.osimg")
        with open(path, "wb") as f:
            f.write(b"x")
        runner = BareMetalRunner()
        with pytest.raises(RunnerError):
            runner.run_image(path)


class TestOsStdlib:
    def test_os_functions(self):
        from ampl.stdlib import os_std
        from ampl.os import Kernel
        k = Kernel()
        k.boot()
        phys = os_std.تخصيص_صفحة_مادية(k)
        k.mmu.use_table(1)
        msg = os_std.ربط_صفحة(k.mmu, 0x1000, phys)
        assert "تم ربط" in msg
        n = os_std.كتابة_ذاكرة(k.mmu, 0x1000, "test")
        assert n == 4
        data = os_std.قراءة_ذاكرة(k.mmu, 0x1000, 4)
        assert data == b"test"

    def test_interrupt_functions(self):
        from ampl.stdlib import os_std
        from ampl.os import Kernel
        k = Kernel()
        msg = os_std.إرسال_مقاطعة(k.interrupts, 20, "device")
        assert "تم إرسال" in msg
