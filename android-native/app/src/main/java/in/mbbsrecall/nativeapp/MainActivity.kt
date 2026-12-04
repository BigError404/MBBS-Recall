package com.mbbsrecall.nativeapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.room.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import java.util.concurrent.TimeUnit
import kotlin.math.max

@Entity(tableName = "topics")
data class Topic(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subject: String,
    val chapter: String,
    val title: String,
    val notes: String = "",
    val dueAt: Long = System.currentTimeMillis(),
    val stability: Double? = null,
    val difficulty: Double? = null,
    val lastReviewAt: Long? = null,
    val reviews: Int = 0,
    val lapses: Int = 0
)
@Entity(tableName = "review_log")
data class ReviewLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val topicId: Long,
    val rating: Int,
    val reviewedAt: Long,
    val intervalDays: Int,
    val retrievability: Double
)
@Dao
interface RecallDao {
    @Query("SELECT * FROM topics ORDER BY subject, chapter, title") fun allTopics(): Flow<List<Topic>>
    @Query("SELECT * FROM topics WHERE dueAt <= :now ORDER BY dueAt") fun dueTopics(now: Long): Flow<List<Topic>>
    @Insert suspend fun add(topic: Topic): Long
    @Update suspend fun update(topic: Topic)
    @Delete suspend fun delete(topic: Topic)
    @Insert suspend fun log(log: ReviewLog)
    @Query("SELECT COUNT(*) FROM topics") fun countTopics(): Flow<Int>
    @Query("SELECT COUNT(*) FROM review_log") fun countReviews(): Flow<Int>
    @Query("SELECT COUNT(*) FROM topics WHERE dueAt <= :now") fun countDue(now: Long): Flow<Int>
    @Query("SELECT * FROM review_log ORDER BY reviewedAt DESC") fun reviewHistory(): Flow<List<ReviewLog>>
}
@Database(entities = [Topic::class, ReviewLog::class], version = 1, exportSchema = false)
abstract class RecallDb : RoomDatabase() {
    abstract fun dao(): RecallDao
    companion object {
        @Volatile private var INSTANCE: RecallDb? = null
        fun get(context: android.content.Context): RecallDb =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(context.applicationContext, RecallDb::class.java, "mbbs-recall.db")
                    .build().also { INSTANCE = it }
            }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dao = RecallDb.get(this).dao()
        setContent { RecallApp(dao) }
    }
}

private val Ink = Color(0xFF172B4D)
private val Muted = Color(0xFF68758A)
private val Canvas = Color(0xFFF5F7FB)
private val Accent = Color(0xFF3767D6)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecallApp(dao: RecallDao) {
    val scope = rememberCoroutineScope()
    val topics by dao.allTopics().collectAsState(initial = emptyList())
    val now = System.currentTimeMillis()
    val due by dao.dueTopics(now).collectAsState(initial = emptyList())
    val totalReviews by dao.countReviews().collectAsState(initial = 0)
    var tab by remember { mutableStateOf("Today") }
    var editing by remember { mutableStateOf<Topic?>(null) }
    var addOpen by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf<Topic?>(null) }
    var showAnswer by remember { mutableStateOf(false) }
    MaterialTheme(colorScheme = lightColorScheme(primary = Accent, background = Canvas, surface = Color.White)) {
        Scaffold(
            containerColor = Canvas,
            topBar = {
                TopAppBar(
                    title = { Column {
                        Text("MBBS Recall", color = Ink, fontWeight = FontWeight.Bold)
                        Text("Theory revision, on schedule", color = Muted, style = MaterialTheme.typography.labelSmall)
                    }},
                    actions = { if (reviewing == null) IconButton(onClick = { addOpen = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Add topic", tint = Accent)
                    } else IconButton(onClick = { reviewing = null; showAnswer = false }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Ink)
                    }}
                )
            },
            bottomBar = {
                if (reviewing == null) NavigationBar(containerColor = Color.White) {
                    listOf("Today", "Topics", "History", "Stats").forEach { item ->
                        NavigationBarItem(selected = tab == item, onClick = { tab = item },
                            icon = { Text(when(item) { "Today" -> "◷"; "Topics" -> "▤"; else -> "▥" }) },
                            label = { Text(item) })
                    }
                }
            },
            floatingActionButton = {
                if (reviewing == null && tab != "Stats") FloatingActionButton(onClick = { addOpen = true }, containerColor = Accent) {
                    Icon(Icons.Default.Add, contentDescription = "Add topic", tint = Color.White)
                }
            }
        ) { padding ->
            if (reviewing != null) {
                ReviewScreen(topic = reviewing!!, reveal = showAnswer, onReveal = { showAnswer = true },
                    onRate = { rating ->
                        val topic = reviewing!!
                        val elapsed = topic.lastReviewAt?.let { max(0.0, (now - it).toDouble() / TimeUnit.DAYS.toMillis(1)) } ?: 0.0
                        val result = Fsrs6.schedule(topic.stability, topic.difficulty, elapsed, rating)
                        scope.launch {
                            dao.update(topic.copy(
                                dueAt = now + TimeUnit.DAYS.toMillis(result.intervalDays.toLong()),
                                stability = result.stability, difficulty = result.difficulty,
                                lastReviewAt = now, reviews = topic.reviews + 1,
                                lapses = topic.lapses + if (rating == 1) 1 else 0
                            ))
                            dao.log(ReviewLog(topicId = topic.id, rating = rating, reviewedAt = now,
                                intervalDays = result.intervalDays, retrievability = result.retrievability))
                        }
                        reviewing = null; showAnswer = false
                    }, modifier = Modifier.padding(padding))
            } else when (tab) {
                "Today" -> TodayScreen(due, topics.size, onStart = { reviewing = it; showAnswer = false }, modifier = Modifier.padding(padding))
                "Topics" -> TopicsScreen(topics, onStart = { reviewing = it; showAnswer = false },
                    onEdit = { editing = it }, onDelete = { scope.launch { dao.delete(it) } }, modifier = Modifier.padding(padding))
                "History" -> HistoryScreen(dao, topics, modifier = Modifier.padding(padding))
                else -> StatsScreen(topics, totalReviews, due.size, modifier = Modifier.padding(padding))
            }
        }
        if (addOpen) AddTopicDialog(onDismiss = { addOpen = false }, onSave = { subject, chapter, title, notes ->
            scope.launch { dao.add(Topic(subject = subject.trim(), chapter = chapter.trim(), title = title.trim(), notes = notes.trim())) }
            addOpen = false
        })
        editing?.let { topic -> EditTopicDialog(topic, onDismiss = { editing = null }, onSave = { updated ->
            scope.launch { dao.update(updated) }; editing = null
        }) }
    }
}

@Composable
fun TodayScreen(due: List<Topic>, total: Int, onStart: (Topic) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(20.dp)) {
        Text("Good morning", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Ink)
        Text("Your revision plan for today", color = Muted)
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("Due today", due.size.toString(), Modifier.weight(1f))
            StatTile("All topics", total.toString(), Modifier.weight(1f))
        }
        Spacer(Modifier.height(22.dp))
        Text(if (due.isEmpty()) "You're all caught up" else "Due for review", style = MaterialTheme.typography.titleLarge, color = Ink, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        if (due.isEmpty()) EmptyState("No topics due right now. Add a theory IMP topic or enjoy the breathing room.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(due, key = { it.id }) { TopicRow(it, onClick = { onStart(it) }) }
        }
    }
}

@Composable
fun TopicsScreen(topics: List<Topic>, onStart: (Topic) -> Unit, onEdit: (Topic) -> Unit, onDelete: (Topic) -> Unit, modifier: Modifier = Modifier) {
    var search by remember { mutableStateOf("") }
    val filtered = topics.filter { listOf(it.subject, it.chapter, it.title).any { value -> value.contains(search, ignoreCase = true) } }
    Column(modifier.fillMaxSize().padding(20.dp)) {
        Text("Your topics", style = MaterialTheme.typography.headlineSmall, color = Ink, fontWeight = FontWeight.Bold)
        Text("${topics.size} topics across your subjects", color = Muted)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(search, { search = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Search subject, chapter or topic") })
        Spacer(Modifier.height(10.dp))
        if (topics.isEmpty()) EmptyState("Start by adding your first theory IMP topic.")
        else if (filtered.isEmpty()) EmptyState("No matching topics. Try another search.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(filtered, key = { it.id }) { topic ->
                TopicRow(topic, onClick = { onStart(topic) }, onEdit = { onEdit(topic) }, onDelete = { pendingDelete = topic })
            }
        }
    }
}


@Composable
fun HistoryScreen(dao: RecallDao, topics: List<Topic>, modifier: Modifier = Modifier) {
    val logs by dao.reviewHistory().collectAsState(initial = emptyList())
    Column(modifier.fillMaxSize().padding(20.dp)) {
        Text("Review history", style = MaterialTheme.typography.headlineSmall, color = Ink, fontWeight = FontWeight.Bold)
        Text("${logs.size} recorded reviews", color = Muted)
        Spacer(Modifier.height(14.dp))
        if (logs.isEmpty()) EmptyState("Your completed topic reviews will appear here.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(logs, key = { it.id }) { log ->
                Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(topics.firstOrNull { it.id == log.topicId }?.title ?: "Deleted topic · #${log.topicId}", color = Ink, fontWeight = FontWeight.SemiBold)\n                        topics.firstOrNull { it.id == log.topicId }?.let { Text("${it.subject} · ${it.chapter}", color = Muted, style = MaterialTheme.typography.labelSmall) }
                        Text("${listOf("Again", "Hard", "Good", "Easy").getOrElse(log.rating - 1) { "Review" }} · next interval: ${log.intervalDays} days",
                            color = Accent)
                        Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(log.reviewedAt)),
                            color = Muted, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
fun EditTopicDialog(topic: Topic, onDismiss: () -> Unit, onSave: (Topic) -> Unit) {
    var subject by remember(topic.id) { mutableStateOf(topic.subject) }
    var chapter by remember(topic.id) { mutableStateOf(topic.chapter) }
    var title by remember(topic.id) { mutableStateOf(topic.title) }
    var notes by remember(topic.id) { mutableStateOf(topic.notes) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Edit topic") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(subject, { subject = it }, label = { Text("Subject") }, singleLine = true)
                OutlinedTextField(chapter, { chapter = it }, label = { Text("Chapter / unit") }, singleLine = true)
                OutlinedTextField(title, { title = it }, label = { Text("IMP topic") }, singleLine = true)
                OutlinedTextField(notes, { notes = it }, label = { Text("Recall notes") }, minLines = 3)
            }
        },
        confirmButton = { TextButton(enabled = subject.isNotBlank() && title.isNotBlank(),
            onClick = { onSave(topic.copy(subject = subject.trim(), chapter = chapter.trim(), title = title.trim(), notes = notes.trim())) }) { Text("Save changes") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
fun StatsScreen(topics: List<Topic>, reviews: Int, due: Int, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(20.dp)) {
        Text("Your progress", style = MaterialTheme.typography.headlineSmall, color = Ink, fontWeight = FontWeight.Bold)
        Text("A simple view of your revision workload", color = Muted)
        Spacer(Modifier.height(18.dp))
        StatTile("Total topics", topics.size.toString(), Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        StatTile("Reviews completed", reviews.toString(), Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        StatTile("Currently due", due.toString(), Modifier.fillMaxWidth())
        Spacer(Modifier.height(18.dp))
        Text("Subject-wise workload", color = Ink, fontWeight = FontWeight.SemiBold)\n        Spacer(Modifier.height(8.dp))\n        topics.groupBy { it.subject }.toSortedMap().forEach { (subject, items) ->\n            val mastered = items.count { (it.stability ?: 0.0) >= 21.0 }\n            Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {\n                Column(Modifier.padding(14.dp)) {\n                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(subject, color = Ink, fontWeight = FontWeight.SemiBold); Text("${items.size} topics", color = Accent) }\n                    Text("${items.count { it.dueAt <= System.currentTimeMillis() }} due · ${items.sumOf { it.reviews }} reviews · $mastered established", color = Muted, style = MaterialTheme.typography.bodySmall)\n                }\n            }\n            Spacer(Modifier.height(7.dp))\n        }\n        Spacer(Modifier.height(10.dp))\n        Text("FSRS-6 schedules each topic using its stability, difficulty and elapsed time. Subject summaries are calculated from your local review data.", color = Muted)
    }
}

@Composable
fun ReviewScreen(topic: Topic, reveal: Boolean, onReveal: () -> Unit, onRate: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(topic.subject.uppercase(), color = Accent, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        Text(topic.chapter, color = Muted)
        Spacer(Modifier.height(12.dp))
        Text(topic.title, style = MaterialTheme.typography.headlineMedium, color = Ink, fontWeight = FontWeight.Bold)
        if (reveal) {
            Text(if (topic.notes.isBlank()) "Mark how well you could recall and reproduce this topic." else topic.notes,
                style = MaterialTheme.typography.bodyLarge, color = Ink)
        } else {
            Text("Study this topic from your notes or textbook. When you're ready, reveal your notes and rate your recall.",
                color = Muted)
            Button(onClick = onReveal, modifier = Modifier.fillMaxWidth()) { Text("Reveal notes / finish study") }
        }
        Spacer(Modifier.weight(1f))
        if (reveal) {
            Text("How well did you recall it?", color = Ink, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(1 to "Again", 2 to "Hard", 3 to "Good", 4 to "Easy").forEach { (grade, label) ->
                    Button(onClick = { onRate(grade) }, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = when(grade) {
                            1 -> Color(0xFFB94B50); 2 -> Color(0xFFC58A35); 3 -> Color(0xFF39856B); else -> Accent
                        }), contentPadding = PaddingValues(horizontal = 3.dp, vertical = 12.dp)) {
                        Text(label, maxLines = 1)
                    }
                }
            }
            Text("Again = couldn't recall · Hard = difficult · Good = recalled · Easy = effortless",
                style = MaterialTheme.typography.labelSmall, color = Muted)
        }
    }
}

@Composable
fun TopicRow(topic: Topic, onClick: () -> Unit, onEdit: (() -> Unit)? = null, onDelete: (() -> Unit)? = null) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(topic.title, color = Ink, fontWeight = FontWeight.SemiBold)
                Text("${topic.subject}  ·  ${topic.chapter}", color = Muted, style = MaterialTheme.typography.bodySmall)
                Text(if (topic.reviews == 0) "New topic" else "Reviewed ${topic.reviews} times", color = Accent, style = MaterialTheme.typography.labelSmall)
            }
            if (onEdit != null) TextButton(onClick = onEdit) { Text("Edit") }
            if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete", color = Color(0xFFB94B50)) }
            if (onEdit == null && onDelete == null) Text("›", color = Accent, style = MaterialTheme.typography.headlineSmall)
        }
    }
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(value, color = Ink, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(label, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun EmptyState(message: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
        Text(message, Modifier.padding(20.dp), color = Muted)
    }
}

@Composable
fun AddTopicDialog(onDismiss: () -> Unit, onSave: (String, String, String, String) -> Unit) {
    var subject by remember { mutableStateOf("") }
    var chapter by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add theory topic") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(subject, { subject = it }, label = { Text("Subject") }, singleLine = true)
                OutlinedTextField(chapter, { chapter = it }, label = { Text("Chapter / unit") }, singleLine = true)
                OutlinedTextField(title, { title = it }, label = { Text("IMP topic") }, singleLine = true)
                OutlinedTextField(notes, { notes = it }, label = { Text("Recall notes (optional)") }, minLines = 2)
            }
        },
        confirmButton = { TextButton(enabled = subject.isNotBlank() && title.isNotBlank(),
            onClick = { onSave(subject, chapter, title, notes) }) { Text("Add topic") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
