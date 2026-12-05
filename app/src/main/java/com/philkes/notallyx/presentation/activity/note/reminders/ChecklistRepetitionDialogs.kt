package com.philkes.notallyx.presentation.activity.note.reminders

import android.content.Context
import android.view.LayoutInflater
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.philkes.notallyx.R
import com.philkes.notallyx.data.model.Repetition
import com.philkes.notallyx.data.model.RepetitionTimeUnit
import com.philkes.notallyx.databinding.DialogReminderCustomRepetitionBinding
import java.text.DateFormatSymbols
import java.util.Calendar

internal fun Context.showRepeatWeekdays(
    selected: Set<Int>,
    defaultDay: Int,
    onSelected: (Repetition) -> Unit,
) {
    val firstDay = Calendar.getInstance().firstDayOfWeek
    val days = List(7) { (firstDay - 1 + it) % 7 + 1 }
    val names = DateFormatSymbols.getInstance().weekdays
    val labels = days.map { names[it] }.toTypedArray()
    val checked = days.map { it in selected.ifEmpty { setOf(defaultDay) } }.toBooleanArray()
    val dialog = MaterialAlertDialogBuilder(this)
        .setTitle(R.string.todo_weekdays)
        .setMultiChoiceItems(labels, checked) { _, index, enabled -> checked[index] = enabled }
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.save, null)
        .show()
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val weekdays = days.filterIndexed { index, _ -> checked[index] }.toSet()
        if (weekdays.isNotEmpty()) {
            onSelected(Repetition(1, RepetitionTimeUnit.WEEKS, weekdays = weekdays))
            dialog.dismiss()
        }
    }
}

internal fun Context.showTaskInterval(
    previous: Repetition?,
    onSelected: (Repetition) -> Unit,
) {
    val binding = DialogReminderCustomRepetitionBinding.inflate(LayoutInflater.from(this))
    val units = mapOf(
        R.id.Minutes to RepetitionTimeUnit.MINUTES,
        R.id.Hours to RepetitionTimeUnit.HOURS,
        R.id.Days to RepetitionTimeUnit.DAYS,
        R.id.Weeks to RepetitionTimeUnit.WEEKS,
        R.id.Months to RepetitionTimeUnit.MONTHS,
        R.id.Years to RepetitionTimeUnit.YEARS,
    )
    binding.Value.setText((previous?.value ?: 1).toString())
    binding.TimeUnitGroup.check(
        units.entries.firstOrNull { it.value == previous?.unit }?.key ?: R.id.Days
    )
    val dialog = MaterialAlertDialogBuilder(this)
        .setTitle(R.string.custom)
        .setView(binding.root)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.save, null)
        .show()
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val interval = binding.Value.text?.toString()?.toIntOrNull()
        val unit = units.getValue(binding.TimeUnitGroup.checkedRadioButtonId)
        if (interval == null || interval !in 1..9999) {
            binding.Value.error = getString(R.string.todo_interval_invalid)
        } else {
            onSelected(Repetition(interval, unit))
            dialog.dismiss()
        }
    }
}
