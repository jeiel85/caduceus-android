"""Tests for check_r8_keep.py (run: python3 tools/test_check_r8_keep.py)."""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import check_r8_keep  # noqa: E402

# Shapes copied from real AGP 9 / R8 mapping.txt files of this app.
KEPT = """\
androidx.work.impl.WorkDatabase_Impl -> androidx.work.impl.WorkDatabase_Impl:
# {"id":"sourceFile","fileName":"WorkDatabase_Impl.java"}
    1:4:void <init>():45:45 -> <init>
    1:10:androidx.sqlite.db.SupportSQLiteOpenHelper createOpenHelper(androidx.room.DatabaseConfiguration):65:65 -> c
com.jeiel85.caduceus.watch.ActivityWorker -> com.jeiel85.caduceus.watch.ActivityWorker:
    7:10:void <init>(android.content.Context,androidx.work.WorkerParameters):15:15 -> <init>
com.jeiel85.caduceus.update.UpdateWorker -> com.jeiel85.caduceus.update.UpdateWorker:
    1:3:void <init>(android.content.Context,androidx.work.WorkerParameters):30:30 -> <init>
com.jeiel85.caduceus.push.NtfySyncWorker -> com.jeiel85.caduceus.push.NtfySyncWorker:
    1:3:void <init>(android.content.Context,androidx.work.WorkerParameters):192:192 -> <init>
com.jeiel85.caduceus.push.PushDetailWorker -> com.jeiel85.caduceus.push.PushDetailWorker:
    1:3:void <init>(android.content.Context,androidx.work.WorkerParameters):27:27 -> <init>
com.jeiel85.caduceus.ui.notify.TaskReplyWorker -> com.jeiel85.caduceus.ui.notify.TaskReplyWorker:
    1:3:void <init>(android.content.Context,androidx.work.WorkerParameters):112:112 -> <init>
"""

# v0.3.0's broken build: the class survives, its constructor does not.
STRIPPED = """\
androidx.work.impl.WorkDatabase_Impl -> androidx.work.impl.WorkDatabase_Impl:
# {"id":"sourceFile","fileName":"WorkDatabase_Impl.java"}
    1:10:androidx.sqlite.db.SupportSQLiteOpenHelper createOpenHelper(androidx.room.DatabaseConfiguration):65:65 -> c
    15:17:void androidx.work.impl.model.DependencyDao_Impl.<init>(androidx.room.RoomDatabase):26:26 -> f
com.jeiel85.caduceus.watch.ActivityWorker -> com.jeiel85.caduceus.watch.ActivityWorker:
    7:10:void <init>(android.content.Context,androidx.work.WorkerParameters):15:15 -> <init>
com.jeiel85.caduceus.update.UpdateWorker -> com.jeiel85.caduceus.update.UpdateWorker:
    1:3:void <init>(android.content.Context,androidx.work.WorkerParameters):30:30 -> <init>
com.jeiel85.caduceus.push.NtfySyncWorker -> com.jeiel85.caduceus.push.NtfySyncWorker:
    1:3:void <init>(android.content.Context,androidx.work.WorkerParameters):192:192 -> <init>
com.jeiel85.caduceus.push.PushDetailWorker -> com.jeiel85.caduceus.push.PushDetailWorker:
    1:3:void <init>(android.content.Context,androidx.work.WorkerParameters):27:27 -> <init>
com.jeiel85.caduceus.ui.notify.TaskReplyWorker -> com.jeiel85.caduceus.ui.notify.TaskReplyWorker:
    1:3:void <init>(android.content.Context,androidx.work.WorkerParameters):112:112 -> <init>
"""


class CheckTest(unittest.TestCase):
    def test_kept_constructors_pass(self):
        self.assertEqual([], check_r8_keep.missing(KEPT))

    def test_removed_constructor_fails(self):
        self.assertEqual(["androidx.work.impl.WorkDatabase_Impl: void <init>()"], check_r8_keep.missing(STRIPPED))

    def test_inlined_constructor_of_another_class_does_not_count(self):
        # "DependencyDao_Impl.<init>" inlined into a WorkDatabase_Impl method is not its constructor.
        self.assertNotIn("void <init>(androidx.room.RoomDatabase)", check_r8_keep.constructors(STRIPPED).get("androidx.work.impl.WorkDatabase_Impl", set()))


if __name__ == "__main__":
    unittest.main()
