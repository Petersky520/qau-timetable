package cn.edu.qau.timetable.data.repo

import android.content.Context
import cn.edu.qau.timetable.core.Campus
import cn.edu.qau.timetable.core.Term
import cn.edu.qau.timetable.core.TermNames
import cn.edu.qau.timetable.data.db.AppDatabase
import cn.edu.qau.timetable.data.model.CourseEventEntity
import cn.edu.qau.timetable.data.model.ExamEntity
import cn.edu.qau.timetable.data.model.GradeEntity
import cn.edu.qau.timetable.data.model.TermEntity
import cn.edu.qau.timetable.data.prefs.AppSettings
import cn.edu.qau.timetable.data.prefs.SettingsStore
import cn.edu.qau.timetable.data.qz.QzPayload
import cn.edu.qau.timetable.data.qz.QzTableParser
import cn.edu.qau.timetable.domain.CourseEvent
import cn.edu.qau.timetable.domain.GradeItem
import cn.edu.qau.timetable.widget.TimetableWidgetProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/**
 * 数据仓库：把「抓取结果」写进 Room，把 Room 读出来给 UI。
 */
class TimetableRepository(
    private val context: Context,
    private val db: AppDatabase,
    val settings: SettingsStore,
) {

    val settingsFlow: Flow<AppSettings> = settings.flow

    fun observeTerms(): Flow<List<TermEntity>> = db.termDao().observeAll()
    fun observeActiveTerm(): Flow<TermEntity?> = db.termDao().observeActive()
    fun observeExams(termId: Long): Flow<List<ExamEntity>> = db.examDao().observeByTerm(termId)
    fun observeGrades(): Flow<List<GradeEntity>> = db.gradeDao().observeAll()

    fun observeCourses(termId: Long): Flow<List<CourseEvent>> =
        db.courseDao().observeByTerm(termId).map { list -> list.map { it.toDomain() } }

    suspend fun coursesNow(termId: Long): List<CourseEvent> =
        db.courseDao().byTerm(termId).map { it.toDomain() }

    suspend fun activeTermEntity(): TermEntity? = db.termDao().active()

    suspend fun activeTerm(): Term? = db.termDao().active()?.toDomain()

    // ------------------------------------------------------------ 学期设置

    /**
     * 保存设置页填的学期信息。
     *
     * 必须**同时**写两个地方，否则周次换算是坏的：
     *   · DataStore 那份是抓取时 [ensureTerm] 的输入；
     *   · 而 `Term.weekOf()`（还有课表网格、提醒、静音、桌面小组件）读的是
     *     Room `terms` 表里那一行的 `startDate`。
     *
     * 之前这里只写 DataStore，`terms` 行建好之后再也没有更新过 ——
     * 于是「第 1 周周一」改了等于没改，周次永远停在第一次导入时猜出来的那一份。
     */
    suspend fun applyTermSettings(
        name: String,
        startMonday: String,
        totalWeeks: Int,
        campus: Campus,
    ): TermEntity {
        // 学期名留空时优先沿用当前学期，而不是重新猜一个 ——
        // 猜出来的名字一旦和现有学期对不上，`byName` 会新建一行，
        // 用户只想改个日期却把课表"改没了"。
        val resolvedName = name.trim().ifBlank {
            db.termDao().active()?.name ?: guessTermName()
        }
        settings.setTerm(resolvedName, startMonday.trim(), totalWeeks)

        val entity = upsertActiveTerm(
            name = resolvedName,
            startMonday = startMonday.trim(),
            totalWeeks = totalWeeks,
            campus = campus,
        )
        runCatching { TimetableWidgetProvider.refresh(context) }
        return entity
    }

    /**
     * 启动时对齐一次：把设置里的学期信息补写到数据库那一行上。
     *
     * 兜的是**升级**场景 —— 2.1 之前设置只写 DataStore，`terms` 行里留着的
     * 还是首次导入课表时按月份猜出来的日期。如果只修「保存」那条路，
     * 老用户装上新版什么也不点的话，那份旧日期会继续算错周次，
     * 看起来就像根本没修。
     *
     * 返回是否真的改动了（改了就说明得重排提醒和静音）。
     */
    suspend fun syncTermFromSettings(): Boolean {
        val current = settings.current()
        val active = db.termDao().active() ?: return false
        val name = current.termName.ifBlank { active.name }
        val upToDate = name == active.name &&
            (current.startMonday.isBlank() || current.startMonday == active.startDate) &&
            current.totalWeeks == active.totalWeeks &&
            Campus.fromName(active.campus) == current.campus
        if (upToDate) return false

        applyTermSettings(
            name = name,
            startMonday = current.startMonday,
            totalWeeks = current.totalWeeks,
            campus = current.campus,
        )
        return true
    }

    /**
     * 切换校区。
     *
     * 校区是全局设置，但课表网格 / 提醒 / 静音的作息时间读的是当前学期的 campus，
     * 所以两边都得写 —— 否则会出现「设置里选了平度、课表还按城阳算时间」。
     */
    suspend fun applyCampus(campus: Campus) {
        settings.setCampus(campus)
        val active = db.termDao().active() ?: return
        if (Campus.fromName(active.campus) != campus) {
            db.termDao().update(active.copy(campus = campus.name))
        }
        runCatching { TimetableWidgetProvider.refresh(context) }
    }

    /**
     * 按学期名 upsert 当前学期，并置为 active。
     *
     * `startMonday` 留空时按学期名粗略估算（和设置页的说明一致：
     * 「留空则按月份粗略估算」）。估算函数是纯函数，同一个学期名结果固定，
     * 不会因为今天几号而漂移。
     */
    private suspend fun upsertActiveTerm(
        name: String,
        startMonday: String,
        totalWeeks: Int,
        campus: Campus,
    ): TermEntity {
        val existing = db.termDao().byName(name)
        val id = if (existing == null) {
            val start = startMonday.ifBlank {
                Term.guessStartMonday(name)?.toString() ?: LocalDate.now().toString()
            }
            db.termDao().insert(
                TermEntity(
                    name = name,
                    startDate = start,
                    totalWeeks = totalWeeks,
                    campus = campus.name,
                    active = true,
                )
            )
        } else {
            db.termDao().update(
                existing.copy(
                    startDate = startMonday.ifBlank { existing.startDate },
                    totalWeeks = totalWeeks,
                    campus = campus.name,
                )
            )
            existing.id
        }
        db.termDao().setActive(id)
        return db.termDao().byName(name)
            ?: TermEntity(
                id = id,
                name = name,
                startDate = startMonday,
                totalWeeks = totalWeeks,
                campus = campus.name,
                active = true,
            )
    }

    // ------------------------------------------------------------ 写入抓取结果

    /**
     * 把一次抓取写入数据库。返回写入条数，失败抛异常由调用方展示。
     */
    /**
     * 把一次抓取写入数据库。
     *
     * 这里**必须**把所有异常都吃下来变成 [IngestResult.message]：
     * 调用方是在 coroutine 里跑的，异常一旦抛出去就会直接杀掉进程
     * （这正是"抓取成功后闪退"的原因）。
     */
    suspend fun ingest(payload: QzPayload, current: AppSettings): IngestResult {
        if (!payload.ok) return IngestResult(0, payload.error.ifBlank { "抓取失败" })

        val result = try {
            when (payload.kind) {
                "kb" -> ingestTimetable(payload, current)
                "exam" -> ingestExams(payload, current)
                "grade" -> ingestGrades(payload, current)
                else -> IngestResult(0, "未知的抓取类型：${payload.kind}")
            }
        } catch (t: Throwable) {
            IngestResult(
                0,
                "导入失败：${t.javaClass.simpleName}${t.message?.let { ": $it" } ?: ""}",
            )
        }

        // 数据变了，顺手把桌面小组件刷新掉（否则要等系统 30 分钟调度）
        if (result.ok) {
            runCatching { TimetableWidgetProvider.refresh(context) }
        }
        return result
    }

    /** 课表相关偏好变更后刷新桌面小部件。 */
    fun refreshWidget() {
        runCatching { TimetableWidgetProvider.refresh(context) }
    }

    /**
     * 抓取入库时找到（或建好）当前学期。
     *
     * 和设置页共用同一个 upsert —— 这样抓取时也会把设置里填的
     * 「第 1 周周一 / 总周数 / 校区」带进 `terms` 表。
     * 以前这里对已存在的学期直接 `return existing`，于是设置页填的东西
     * 只有在**第一次**导入时才会生效。
     */
    private suspend fun ensureTerm(current: AppSettings): TermEntity =
        upsertActiveTerm(
            name = current.termName.ifBlank { guessTermName() },
            startMonday = current.startMonday,
            totalWeeks = current.totalWeeks,
            campus = current.campus,
        )

    private suspend fun ingestTimetable(p: QzPayload, current: AppSettings): IngestResult {
        val events = QzTableParser.parseTimetable(p.rows, p.rowspans)
        if (events.isEmpty()) {
            return IngestResult(0, "未找到可导入的课程，请确认教务网页已显示本学期课表。")
        }
        val explicitName = TermNames.normalize(p.termName)
        val term = if (explicitName != null && explicitName != current.termName) {
            val saved = upsertTermRow(
                name = explicitName,
                startMonday = "",
                totalWeeks = current.totalWeeks,
                campus = current.campus,
            )
            activateTermRow(saved)
            saved
        } else {
            ensureTerm(current)
        }
        val entities = events.mapIndexed { idx, e ->
            CourseEventEntity.fromDomain(term.id, e, colorSeed = idx)
        }
        db.courseDao().replaceTerm(term.id, entities)
        return IngestResult(entities.size, "", termId = term.id)
    }

    /**
     * 多学期课表批量入库。
     *
     * 规则：
     *   - 每个学期按规范化后的 `name`（如 `2025-2026-1`）落到独立的 `terms` 行和 `termId` 下；
     *   - 已存在的学期保留用户校准过的开学日期、总周数和校区，只替换该学期的课程行；
     *   - 解析不到课程的学期**不覆盖**本地已有数据，只在结果里记录跳过原因；
     *   - 全部写完后选定一个激活学期（优先保留原激活学期），并同步 DataStore 的学期设置，
     *     否则下次启动 `syncTermFromSettings()` 会把刚选好的学期改回去。
     */
    suspend fun ingestMultiTimetable(
        payloads: List<QzPayload>,
        current: AppSettings,
    ): IngestResult {
        val previousActiveName = db.termDao().active()?.name
        val importedNames = LinkedHashSet<String>()
        val failures = mutableListOf<String>()
        var totalCourses = 0

        try {
            for (p in payloads) {
                val rawName = p.termName.trim()
                val name = TermNames.normalize(rawName)
                    ?: rawName.ifBlank { null }
                if (name == null) {
                    failures += "未识别学期"
                    continue
                }
                if (name in importedNames) continue
                if (!p.ok) {
                    failures += "$name：${p.error.ifBlank { "抓取失败" }}"
                    continue
                }
                val events = try {
                    QzTableParser.parseTimetable(p.rows, p.rowspans)
                } catch (t: Throwable) {
                    failures += "$name：表格解析失败"
                    continue
                }
                val existing = db.termDao().byName(name)
                if (events.isEmpty()) {
                    if (existing == null) {
                        // 已确认是该学期的响应，只是本学期还没排课：建一个空学期行，
                        // 让「学期」下拉里能看到它（显示“本学期暂无课程”），而不是像没同步过一样。
                        val start = Term.guessStartMonday(name)?.toString() ?: LocalDate.now().toString()
                        db.termDao().insert(
                            TermEntity(
                                name = name,
                                startDate = start,
                                totalWeeks = current.totalWeeks,
                                campus = current.campus.name,
                                active = false,
                            )
                        )
                        failures += "$name：课表页面为空，暂无课程"
                    } else {
                        failures += "$name：无可导入课程，已保留原有课表"
                    }
                    continue
                }
                val term = if (existing != null) {
                    val updated = existing.copy(active = false)
                    db.termDao().update(updated)
                    updated
                } else {
                    val start = Term.guessStartMonday(name)?.toString() ?: LocalDate.now().toString()
                    val newId = db.termDao().insert(
                        TermEntity(
                            name = name,
                            startDate = start,
                            totalWeeks = current.totalWeeks,
                            campus = current.campus.name,
                            active = false,
                        )
                    )
                    TermEntity(
                        id = newId,
                        name = name,
                        startDate = start,
                        totalWeeks = current.totalWeeks,
                        campus = current.campus.name,
                        active = false,
                    )
                }
                val entities = events.mapIndexed { idx, e ->
                    CourseEventEntity.fromDomain(term.id, e, colorSeed = idx)
                }
                db.courseDao().replaceTerm(term.id, entities)
                importedNames += name
                totalCourses += entities.size
            }
        } catch (t: Throwable) {
            return IngestResult(
                0,
                "多学期导入失败：${t.javaClass.simpleName}${t.message?.let { ": $it" } ?: ""}",
            )
        }

        if (importedNames.isEmpty()) {
            return IngestResult(
                0,
                failures.take(4).joinToString("；").ifBlank { "未从教务处抓取到任何学期的课表。" },
            )
        }

        val activeName = chooseActiveAfterMultiImport(
            candidates = importedNames.toList(),
            previousActive = previousActiveName,
            settingsTerm = current.termName,
            calendarTerm = guessTermName(),
        )
        val activeEntity = activeName?.let { db.termDao().byName(it) }
        if (activeEntity != null) {
            activateTermRow(activeEntity)
            runCatching { TimetableWidgetProvider.refresh(context) }
        }
        val note = when {
            failures.isEmpty() -> ""
            failures.size <= 2 -> failures.joinToString("；")
            else -> "${failures.take(2).joinToString("；")} 等 ${failures.size} 个学期未导入"
        }
        return IngestResult(
            count = totalCourses,
            message = "",
            termId = activeEntity?.id ?: -1,
            termsCount = importedNames.size,
            note = note,
        )
    }

    /** 切换当前查看（激活）的学期，并同步设置里的学期信息。 */
    suspend fun switchActiveTerm(termId: Long): TermEntity? {
        val entity = db.termDao().byId(termId) ?: return null
        activateTermRow(entity)
        runCatching { TimetableWidgetProvider.refresh(context) }
        return entity
    }

    private suspend fun activateTermRow(entity: TermEntity) {
        db.termDao().setActive(entity.id)
        settings.setTerm(entity.name, entity.startDate, entity.totalWeeks)
        settings.setCampus(Campus.fromName(entity.campus))
    }

    private suspend fun upsertTermRow(
        name: String,
        startMonday: String,
        totalWeeks: Int,
        campus: Campus,
    ): TermEntity {
        val existing = db.termDao().byName(name)
        if (existing != null) {
            val updated = existing.copy(
                startDate = startMonday.ifBlank { existing.startDate },
                totalWeeks = totalWeeks,
                campus = campus.name,
            )
            db.termDao().update(updated)
            return updated
        }
        val start = startMonday.ifBlank {
            Term.guessStartMonday(name)?.toString() ?: LocalDate.now().toString()
        }
        val id = db.termDao().insert(
            TermEntity(
                name = name,
                startDate = start,
                totalWeeks = totalWeeks,
                campus = campus.name,
                active = false,
            )
        )
        return TermEntity(id = id, name = name, startDate = start, totalWeeks = totalWeeks, campus = campus.name)
    }

    private suspend fun ingestExams(p: QzPayload, current: AppSettings): IngestResult {
        val items = QzTableParser.parseExams(p.rows)
        if (items.isEmpty()) {
            return IngestResult(0, "未找到可导入的考试安排，请确认教务网页已显示本学期考试信息。")
        }
        val term = ensureTerm(current)
        db.examDao().replaceTerm(
            term.id,
            items.map {
                ExamEntity(
                    termId = term.id,
                    course = it.course,
                    date = it.date,
                    time = it.time,
                    room = it.room,
                    seat = it.seat,
                    note = it.note,
                )
            },
        )
        return IngestResult(items.size, "", termId = term.id)
    }

    private suspend fun ingestGrades(p: QzPayload, current: AppSettings): IngestResult {
        val items: List<GradeItem> = QzTableParser.parseGrades(p.rows)
        if (items.isEmpty()) return IngestResult(0, "没有解析出成绩")
        val term = ensureTerm(current)

        // 按学期**先删后插**。之前只 insert 不 delete，
        // 每抓一次就多一份，52 门课里一大半是重复记录。
        items.map { it.term }.filter { it.isNotBlank() }.distinct()
            .forEach { db.gradeDao().deleteByTermName(it) }

        db.gradeDao().insertAll(
            items.map {
                GradeEntity(
                    termId = term.id,
                    termName = it.term.ifBlank { current.termName },
                    course = it.course,
                    credit = it.credit,
                    score = it.score,
                    gpa = it.gpa,
                    kind = it.kind,
                )
            }
        )
        return IngestResult(items.size, "")
    }

    /** 没配置学期名时，按当前日期猜一个，例如 2026-2027-1。 */
    fun guessTermName(today: LocalDate = LocalDate.now()): String = TermNames.currentByDate(today)

    data class IngestResult(
        val count: Int,
        val message: String = "",
        val termId: Long = -1,
        /** 本次成功导入的学期数量（多学期导入时大于 1）。 */
        val termsCount: Int = 0,
        /** 部分学期未导入的附加说明，不影响 [ok] 判定。 */
        val note: String = "",
    ) {
        val ok: Boolean get() = message.isEmpty()
    }

    companion object {
        /** 多学期导入后应激活哪个学期：原激活学期 > 设置中的当前学期 > 今天所在学期 > 最新学期。 */
        fun chooseActiveAfterMultiImport(
            candidates: List<String>,
            previousActive: String?,
            settingsTerm: String?,
            calendarTerm: String,
        ): String? {
            if (candidates.isEmpty()) return null
            previousActive?.takeIf { it in candidates }?.let { return it }
            TermNames.normalize(settingsTerm)?.takeIf { it in candidates }?.let { return it }
            if (calendarTerm in candidates) return calendarTerm
            return candidates.maxOrNull()
        }
    }
}
