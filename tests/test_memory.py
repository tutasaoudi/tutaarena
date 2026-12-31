"""اختبارات نظام إدارة الذاكرة وRuntime (المرحلة H)."""

import pytest

from ampl.memory import Arena, MemoryManager, MemoryError_ampl, ReferenceCounter
from ampl.vm import VirtualMachine
from ampl.compiler import compile_program


# -- Arena -------------------------------------------------------------------

def test_arena_alloc_and_reset():
    arena = Arena("test", capacity=1024)
    p1 = arena.alloc(100)
    p2 = arena.alloc(200)
    assert p2 == p1 + 100
    assert arena.used == 300
    assert arena.peak == 300
    arena.reset()
    assert arena.used == 0


def test_arena_overflow():
    arena = Arena("small", capacity=100)
    arena.alloc(80)
    with pytest.raises(MemoryError_ampl):
        arena.alloc(50)  # 80 + 50 > 100


def test_arena_peak_tracking():
    arena = Arena("peak", capacity=1000)
    arena.alloc(500)
    arena.reset()
    arena.alloc(700)
    assert arena.peak == 700


# -- Reference Counter --------------------------------------------------------

def test_refcount_retain_release():
    rc = ReferenceCounter()
    rc.retain(1)
    rc.retain(1)
    assert rc.is_alive(1)
    assert rc.release(1) == 1
    assert rc.is_alive(1)
    assert rc.release(1) == 0
    assert not rc.is_alive(1)


def test_refcount_alive_count():
    rc = ReferenceCounter()
    rc.retain(1)
    rc.retain(2)
    rc.release(1)
    assert rc.alive_count() == 1


# -- Memory Manager -----------------------------------------------------------

def test_memory_manager_alloc_object():
    mm = MemoryManager()
    oid = mm.alloc_object([1, 2, 3], arena_name="heap")
    assert oid > 0
    assert mm.stats.arena_allocations == 1
    assert mm.stats.objects_tracked == 1


def test_memory_manager_free_object():
    mm = MemoryManager()
    oid = mm.alloc_object([1, 2, 3])
    mm.free_object(oid)
    assert mm.stats.objects_tracked == 0


def test_memory_manager_stats():
    mm = MemoryManager()
    for _ in range(5):
        mm.alloc_object("نص", arena_name="heap")
    assert mm.stats.arena_allocations == 5
    assert mm.stats.arena_used > 0


def test_memory_manager_gc_disabled():
    mm = MemoryManager(gc_enabled=False)
    oid = mm.alloc_object([1, 2, 3])
    collected = mm.collect_garbage({oid})
    assert collected == 0  # GC غير مفعّل


def test_memory_manager_gc_enabled():
    mm = MemoryManager(gc_enabled=True)
    oid1 = mm.alloc_object([1, 2, 3])
    oid2 = mm.alloc_object([4, 5, 6])
    # الجذر هو oid1 فقط — oid2 غير قابل للوصول
    collected = mm.collect_garbage({oid1})
    assert collected == 1
    assert oid2 not in mm._object_registry


def test_memory_manager_gc_keeps_reachable():
    mm = MemoryManager(gc_enabled=True)
    oid1 = mm.alloc_object([1, 2, 3])
    collected = mm.collect_garbage({oid1})
    assert collected == 0
    assert oid1 in mm._object_registry


# -- VM مع إدارة الذاكرة -------------------------------------------------------

def test_vm_creates_vector_with_memory_tracking():
    vm = VirtualMachine()
    vm.load([
        ("LOAD_CONST", 1),
        ("LOAD_CONST", 2),
        ("LOAD_CONST", 3),
        ("MAKE_VECTOR", 3),
        ("STORE_VAR", "v"),
    ], {})
    vm.run()
    assert vm.memory.stats.arena_allocations == 1
    assert "v" in vm.vars


def test_vm_memory_stats_report():
    vm = VirtualMachine()
    vm.load([
        ("LOAD_CONST", 1),
        ("LOAD_CONST", 2),
        ("MAKE_VECTOR", 2),
        ("STORE_VAR", "v"),
    ], {})
    vm.run()
    report = vm.memory_stats()
    assert "الذاكرة المستخدمة" in report


def test_vm_gc_collects_unreachable():
    vm = VirtualMachine(gc_enabled=True)
    vm.load([
        ("LOAD_CONST", 1),
        ("LOAD_CONST", 2),
        ("MAKE_VECTOR", 2),      # كائن 1 — سيُخزّن في v
        ("STORE_VAR", "v"),
        ("LOAD_CONST", 3),
        ("LOAD_CONST", 4),
        ("MAKE_VECTOR", 2),      # كائن 2 — لن يُخزّن (غير قابل للوصول)
    ], {})
    vm.run()
    # بعد التنفيذ، الكائن الثاني على المكدّس — لذا هو جذر. ننظّف المكدّس:
    vm.stack.clear()
    collected = vm.collect_garbage()
    assert collected >= 1


def test_compile_program_runs_with_memory():
    result = compile_program(
        "تعريف متجه_أ = متجه(1, 2, 3)\nعرض متجه_أ",
        run=True,
    )
    assert result.success
    assert result.output == ["[1, 2, 3]"]


def test_memory_example_runs():
    """برنامج AMPL يستخدم كائنات تُدار ذاكرياً."""
    result = compile_program(
        "تعريف أ = متجه(1, 2, 3)\nتعريف ب = متجه(4, 5, 6)\nعرض أ",
        run=True,
    )
    assert result.success
    assert result.output == ["[1, 2, 3]"]
