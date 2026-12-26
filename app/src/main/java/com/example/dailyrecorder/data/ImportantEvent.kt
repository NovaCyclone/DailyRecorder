package com.example.dailyrecorder.data

/**
 * One named variable of an important-event class, for example 时间 / 地点 / 人物.
 *
 * Elements belong to their class. They are only names here; the concrete
 * contents are filled in when the class is inserted into a diary.
 */
data class ImportantEventElement(
    val id: String,
    val name: String,
    val visible: Boolean = true
)

/**
 * An important-event class (a template): a name plus the event elements that
 * act as its variable names.
 *
 * The list screen lists these classes. The editor adds or removes elements and
 * the diary flow asks for one value per element when inserting the class.
 */
data class ImportantEvent(
    val id: String,
    val name: String,
    val elements: List<ImportantEventElement>,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * One filled value of an element.
 *
 * [elementName] is a snapshot, so later changes to the class never rewrite an
 * occurrence that is already inserted in a diary.
 */
data class ImportantEventValue(
    val elementId: String,
    val elementName: String,
    val value: String
)

/**
 * One filled occurrence of an [ImportantEvent] class, inserted into a diary.
 *
 * The class name and element names are snapshots: editing or deleting the class
 * afterwards leaves the diary card exactly as it was written.
 */
data class ImportantEventInstance(
    val id: String,
    val eventId: String,
    val eventName: String,
    val values: List<ImportantEventValue>,
    val createdAt: Long
) {
    val filledValues: List<ImportantEventValue>
        get() = values.filter { value -> value.value.isNotBlank() }
}
