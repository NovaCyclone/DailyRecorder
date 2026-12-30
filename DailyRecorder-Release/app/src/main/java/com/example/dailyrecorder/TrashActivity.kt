package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.DiaryRepository
import com.example.dailyrecorder.data.LongNoteRepository
import com.example.dailyrecorder.data.TrashStore
import com.example.dailyrecorder.databinding.ActivityTrashBinding
import com.example.dailyrecorder.security.SecurityModule
import com.example.dailyrecorder.security.SecuritySession
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ThemeUi
import com.example.dailyrecorder.ui.TrashAdapter

/**
 * The "最近删除" list of either diaries or long notes.
 *
 * Items can only be restored here. They are moved out of the active area when
 * deleted and are removed for good once the retention period has elapsed.
 * There is deliberately no "delete now" action.
 */
class TrashActivity : BaseActivity() {

    companion object {
        const val MODULE_DIARY = "diary"
        const val MODULE_LONG_NOTE = "long_note"

        private const val EXTRA_MODULE = "extra_trash_module"

        fun open(context: Context, module: String) {
            val intent = Intent(context, TrashActivity::class.java).apply {
                putExtra(EXTRA_MODULE, module)
            }
            context.startActivity(intent)
        }

        /**
         * True when entering this module's recently-deleted folder needs the
         * PIN: either the optional encryption is on or a protected entry was
         * deleted (its own encryption must never be exposed without the PIN).
         */
        fun requiresPin(context: Context, module: String): Boolean {
            val securityModule = if (module == MODULE_LONG_NOTE) {
                SecurityModule.LONG_NOTE
            } else {
                SecurityModule.DIARY
            }
            if (SecurityStore.isTrashEncrypted(context, securityModule)) return true
            return if (module == MODULE_LONG_NOTE) {
                LongNoteRepository.from(context).hasProtectedTrash()
            } else {
                DiaryRepository.from(context).hasProtectedTrash()
            }
        }
    }

    private lateinit var binding: ActivityTrashBinding
    private lateinit var diaryRepository: DiaryRepository
    private lateinit var longNoteRepository: LongNoteRepository
    private var module = MODULE_DIARY

    private val adapter = TrashAdapter { row -> restore(row) }

    val trashSecurityModule: SecurityModule
        get() = if (module == MODULE_LONG_NOTE) {
            SecurityModule.LONG_NOTE
        } else {
            SecurityModule.DIARY
        }

    fun requiresTrashPin(): Boolean = requiresPin(this, module)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        module = intent.getStringExtra(EXTRA_MODULE)
            ?.takeIf { value -> value == MODULE_LONG_NOTE }
            ?: MODULE_DIARY
        diaryRepository = DiaryRepository.from(this)
        longNoteRepository = LongNoteRepository.from(this)

        binding = ActivityTrashBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.title = getString(R.string.recently_deleted)
        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_edit) {
                EditTrashActivity.open(this, module)
                true
            } else {
                false
            }
        }
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        applyAppearance()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || isDestroyed) return
        applyAppearance()
        refresh()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    override fun onDestroy() {
        if (isFinishing) {
            SecuritySession.hideTrash(trashSecurityModule)
        }
        super.onDestroy()
    }

    private fun refresh() {
        val rows = if (module == MODULE_LONG_NOTE) {
            longNoteRepository.recentlyDeleted().map { entry ->
                TrashRow(
                    id = entry.id,
                    key = entry.noteId.toString(),
                    title = entry.title.ifBlank { getString(R.string.long_note_untitled) },
                    deletedAt = entry.deletedAt,
                    protected = entry.protected,
                    diary = false
                )
            }
        } else {
            diaryRepository.recentlyDeleted().map { entry ->
                TrashRow(
                    id = entry.id,
                    key = entry.date,
                    title = entry.title.ifBlank { DiaryDates.display(entry.date) },
                    deletedAt = entry.deletedAt,
                    protected = entry.protected,
                    diary = true
                )
            }
        }
        adapter.submitList(rows)
        binding.recyclerView.isVisible = rows.isNotEmpty()
        binding.emptyState.isVisible = rows.isEmpty()
        binding.emptySubtitle.text = getString(
            R.string.trash_empty_subtitle,
            TrashStore.RETENTION_DAYS
        )
    }

    private fun restore(row: TrashRow) {
        if (row.diary) {
            if (diaryRepository.exists(row.key)) {
                toast(R.string.trash_restore_date_conflict)
                return
            }
            if (!diaryRepository.restoreFromTrash(row.id)) {
                toast(R.string.trash_restore_failed)
                return
            }
        } else {
            val noteId = row.key.toIntOrNull()
            if (noteId == null || longNoteRepository.exists(noteId)) {
                toast(R.string.trash_restore_id_conflict)
                return
            }
            if (!longNoteRepository.restoreFromTrash(row.id)) {
                toast(R.string.trash_restore_failed)
                return
            }
        }
        toast(R.string.trash_restored)
        refresh()
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        binding.emptyTitle.setTextColor(AppearanceCards.contentColor(this))
        binding.emptySubtitle.setTextColor(AppearanceCards.mutedContentColor(this))
    }

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }
}

/** One row shown in the "最近删除" list. */
data class TrashRow(
    val id: String,
    val key: String,
    val title: String,
    val deletedAt: Long,
    val protected: Boolean,
    val diary: Boolean
)
