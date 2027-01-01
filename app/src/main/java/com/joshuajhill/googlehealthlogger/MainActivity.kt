package com.joshuajhill.googlehealthlogger

import android.app.Activity
import android.app.Application
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PostAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.rememberAsyncImagePainter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val context = LocalContext.current
            val darkTheme = isSystemInDarkTheme()

            // Dynamic Material 3 color schemes (following system theme and wallpaper accent)
            val colorScheme = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

            // Dynamically synchronize status bar and nav bar icons with current theme
            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val window = (view.context as Activity).window
                    val insetsController = WindowCompat.getInsetsController(window, view)
                    // When darkTheme is true, light status bar icons are needed (isAppearanceLightStatusBars = false)
                    // When darkTheme is false, dark status bar icons are needed (isAppearanceLightStatusBars = true)
                    insetsController.isAppearanceLightStatusBars = !darkTheme
                    insetsController.isAppearanceLightNavigationBars = !darkTheme
                }
            }

            MaterialTheme(colorScheme = colorScheme) {
                // Surface fills the entire window edge-to-edge so the background color extends behind the status bar
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    NutritionLoggerApp()
                }
            }
        }
    }
}

enum class MealSelection(val label: String, val healthConnectType: Int) {
    AUTO("Auto", MealType.MEAL_TYPE_UNKNOWN),
    BREAKFAST("Breakfast", MealType.MEAL_TYPE_BREAKFAST),
    LUNCH("Lunch", MealType.MEAL_TYPE_LUNCH),
    DINNER("Dinner", MealType.MEAL_TYPE_DINNER),
    SNACK("Snack", MealType.MEAL_TYPE_SNACK)
}

data class NutritionItem(
    val recordId: String? = null,
    val name: String,
    val quantity: String,
    val unit: String,
    val calories: String,
    val protein: String,
    val carbs: String,
    val fat: String,
    val fiber: String,
    val baseQuantity: String = quantity,
    val baseCalories: String = calories,
    val baseProtein: String = protein,
    val baseCarbs: String = carbs,
    val baseFat: String = fat,
    val baseFiber: String = fiber,
)

data class GeminiExecutionResult(
    val items: List<NutritionItem>,
    val usedPaidTier: Boolean,
)

data class QueryHistoryItem(
    val id: String = UUID.randomUUID().toString(),
    val promptText: String,
    val imageUris: List<String>,
    val timestamp: Long = System.currentTimeMillis(),
    val loggedRecordIds: List<String> = emptyList(),
    val items: List<NutritionItem> = emptyList(),
)

fun matchesHistoryQuery(item: QueryHistoryItem, query: String): Boolean {
    val terms = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return terms.all { term ->
        item.promptText.contains(term, ignoreCase = true) ||
            item.items.any { it.name.contains(term, ignoreCase = true) }
    }
}

const val DEFAULT_MAX_HISTORY_SIZE = 50
const val MIN_HISTORY_SIZE = 1
const val MAX_HISTORY_SIZE = 1000

fun sanitizeMaxHistorySize(value: Int): Int =
    value.coerceIn(MIN_HISTORY_SIZE, MAX_HISTORY_SIZE)

fun trimHistoryToSize(
    history: List<QueryHistoryItem>,
    maxSize: Int,
): List<QueryHistoryItem> = history.take(sanitizeMaxHistorySize(maxSize))

fun filterQueryHistory(
    history: List<QueryHistoryItem>,
    query: String,
): List<QueryHistoryItem> {
    if (query.isBlank()) return history
    return history.filter { matchesHistoryQuery(it, query) }
}

fun saveHistory(history: List<QueryHistoryItem>, prefs: SharedPreferences) {
    val array = JSONArray()
    for (item in history) {
        val obj = JSONObject().apply {
            put("id", item.id)
            put("promptText", item.promptText)
            put("timestamp", item.timestamp)

            val urisArr = JSONArray()
            item.imageUris.forEach { urisArr.put(it) }
            put("imageUris", urisArr)

            val recIdsArr = JSONArray()
            item.loggedRecordIds.forEach { recIdsArr.put(it) }
            put("loggedRecordIds", recIdsArr)

            val itemsArr = JSONArray()
            item.items.forEach { nut ->
                val nutObj = JSONObject().apply {
                    put("recordId", nut.recordId ?: "")
                    put("name", nut.name)
                    put("quantity", nut.quantity)
                    put("unit", nut.unit)
                    put("calories", nut.calories)
                    put("protein", nut.protein)
                    put("carbs", nut.carbs)
                    put("fat", nut.fat)
                    put("fiber", nut.fiber)
                    put("baseQuantity", nut.baseQuantity)
                    put("baseCalories", nut.baseCalories)
                    put("baseProtein", nut.baseProtein)
                    put("baseCarbs", nut.baseCarbs)
                    put("baseFat", nut.baseFat)
                    put("baseFiber", nut.baseFiber)
                }
                itemsArr.put(nutObj)
            }
            put("items", itemsArr)
        }
        array.put(obj)
    }
    val jsonStr = array.toString()
    prefs.edit {
        putString("query_history_v2", jsonStr)
        putString("query_history_v1", jsonStr)
    }
}

fun parseHistoryJson(jsonStr: String): List<QueryHistoryItem> {
    val list = mutableListOf<QueryHistoryItem>()
    try {
        val array = JSONArray(jsonStr)
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val id = obj.optString("id", UUID.randomUUID().toString())
            val prompt = obj.optString("promptText", "")
            val ts = obj.optLong("timestamp", System.currentTimeMillis())

            val urisArr = obj.optJSONArray("imageUris") ?: JSONArray()
            val uris = mutableListOf<String>()
            for (j in 0 until urisArr.length()) {
                uris.add(urisArr.getString(j))
            }

            val recIdsArr = obj.optJSONArray("loggedRecordIds") ?: JSONArray()
            val recIds = mutableListOf<String>()
            for (j in 0 until recIdsArr.length()) {
                recIds.add(recIdsArr.getString(j))
            }

            val itemsArr = obj.optJSONArray("items") ?: JSONArray()
            val itemsList = mutableListOf<NutritionItem>()
            for (j in 0 until itemsArr.length()) {
                val nutObj = itemsArr.getJSONObject(j)
                val recId = nutObj.optString("recordId", "").ifBlank { null }
                val q = nutObj.optString("quantity", "1")
                val c = nutObj.optString("calories", "0")
                val p = nutObj.optString("protein", "0")
                val cb = nutObj.optString("carbs", "0")
                val f = nutObj.optString("fat", "0")
                val fib = nutObj.optString("fiber", "0")
                itemsList.add(
                    NutritionItem(
                        recordId = recId,
                        name = nutObj.optString("name", ""),
                        quantity = q,
                        unit = nutObj.optString("unit", "serving"),
                        calories = c,
                        protein = p,
                        carbs = cb,
                        fat = f,
                        fiber = fib,
                        baseQuantity = nutObj.optString("baseQuantity", q),
                        baseCalories = nutObj.optString("baseCalories", c),
                        baseProtein = nutObj.optString("baseProtein", p),
                        baseCarbs = nutObj.optString("baseCarbs", cb),
                        baseFat = nutObj.optString("baseFat", f),
                        baseFiber = nutObj.optString("baseFiber", fib)
                    )
                )
            }

            list.add(QueryHistoryItem(id, prompt, uris, ts, recIds, itemsList))
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
    return list
}

fun loadHistory(prefs: SharedPreferences): List<QueryHistoryItem> {
    val v2Str = prefs.getString("query_history_v2", null)
    if (!v2Str.isNullOrBlank()) {
        val list = parseHistoryJson(v2Str)
        if (list.isNotEmpty()) return list
    }
    val v1Str = prefs.getString("query_history_v1", null)
    if (!v1Str.isNullOrBlank()) {
        val list = parseHistoryJson(v1Str)
        if (list.isNotEmpty()) return list
    }
    return emptyList()
}

fun saveImageToInternalStorage(context: Context, uri: Uri): Uri {
    if (uri.scheme == "file" && uri.path?.contains("history_photos") == true) {
        return uri
    }
    return try {
        val inputStream = context.contentResolver.openInputStream(uri) ?: return uri
        val dir = File(context.filesDir, "history_photos").apply { mkdirs() }
        val file = File(dir, "img_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg")
        val outputStream = java.io.FileOutputStream(file)
        inputStream.use { input ->
            outputStream.use { output ->
                input.copyTo(output)
            }
        }
        Uri.fromFile(file)
    } catch (e: Exception) {
        e.printStackTrace()
        uri
    }
}

fun scaleItemByQuantity(item: NutritionItem, newQuantityStr: String): NutritionItem {
    val newQ = newQuantityStr.toDoubleOrNull()
    val baseQ = item.baseQuantity.toDoubleOrNull()

    if (newQ == null || baseQ == null || baseQ == 0.0) {
        return item.copy(quantity = newQuantityStr)
    }

    val ratio = newQ / baseQ
    return item.copy(
        quantity = newQuantityStr,
        calories = formatNumber((item.baseCalories.toDoubleOrNull() ?: 0.0) * ratio),
        protein = formatNumber((item.baseProtein.toDoubleOrNull() ?: 0.0) * ratio),
        carbs = formatNumber((item.baseCarbs.toDoubleOrNull() ?: 0.0) * ratio),
        fat = formatNumber((item.baseFat.toDoubleOrNull() ?: 0.0) * ratio),
        fiber = formatNumber((item.baseFiber.toDoubleOrNull() ?: 0.0) * ratio)
    )
}

fun updateItemMacro(item: NutritionItem, field: String, newValueStr: String): NutritionItem {
    val newMacro = newValueStr.toDoubleOrNull()
    val currentQ = item.quantity.toDoubleOrNull()
    val baseQ = item.baseQuantity.toDoubleOrNull()

    val newBaseMacro = if (newMacro != null && currentQ != null && currentQ > 0.0 && baseQ != null) {
        formatNumber(newMacro * (baseQ / currentQ))
    } else {
        newValueStr
    }

    return when (field) {
        "calories" -> item.copy(calories = newValueStr, baseCalories = newBaseMacro)
        "protein" -> item.copy(protein = newValueStr, baseProtein = newBaseMacro)
        "carbs" -> item.copy(carbs = newValueStr, baseCarbs = newBaseMacro)
        "fat" -> item.copy(fat = newValueStr, baseFat = newBaseMacro)
        "fiber" -> item.copy(fiber = newValueStr, baseFiber = newBaseMacro)
        else -> item
    }
}

// Helpers
fun formatNumber(value: Double): String {
    return if ((value % 1.0 == 0.0)) {
        value.toInt().toString()
    } else {
        String.format(java.util.Locale.US, "%.1f", value)
    }
}

fun createTempImageUri(context: Context): Uri {
    val dir = File(context.cacheDir, "camera_photos").apply { mkdirs() }
    val file = File.createTempFile("meal_${System.currentTimeMillis()}_", ".jpg", dir)
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

fun processAndCompressImage(context: Context, uri: Uri): String {
    val inputStream = context.contentResolver.openInputStream(uri)
        ?: throw Exception("Could not open image stream")
    val originalBitmap = BitmapFactory.decodeStream(inputStream)
    inputStream.close()

    val maxDimension = 2048
    val width = originalBitmap.width
    val height = originalBitmap.height

    val scaledBitmap = if (width > maxDimension || height > maxDimension) {
        val ratio = width.toFloat() / height.toFloat()
        val targetWidth = if (ratio > 1f) maxDimension else (maxDimension * ratio).toInt()
        val targetHeight = if (ratio > 1f) (maxDimension / ratio).toInt() else maxDimension
        Bitmap.createScaledBitmap(originalBitmap, targetWidth, targetHeight, true)
    } else {
        originalBitmap
    }

    val outputStream = ByteArrayOutputStream()
    scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 88, outputStream)
    return Base64.encodeToString(outputStream.toByteArray(), Base64.NO_WRAP)
}

enum class GeminiModel(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val apiUrl: String
) {
    GEMINI_4_HELIUM(
        id = "gemini-4-helium",
        displayName = "Gemini 4 Helium",
        shortLabel = "Helium",
        apiUrl = "https://generativelanguage.googleapis.com/v1beta/models/gemini-4-helium:generateContent"
    ),
    GEMINI_4_NEON(
        id = "gemini-4-neon",
        displayName = "Gemini 4 Neon",
        shortLabel = "Neon",
        apiUrl = "https://generativelanguage.googleapis.com/v1beta/models/gemini-4-neon:generateContent"
    );

    companion object {
        fun fromId(id: String?, default: GeminiModel): GeminiModel =
            entries.find { it.id == id } ?: default
    }
}

private const val GEMINI_CONNECT_TIMEOUT_SECONDS = 30L
private const val GEMINI_WRITE_TIMEOUT_SECONDS = 60L
private const val GEMINI_READ_TIMEOUT_SECONDS = 300L
private const val GEMINI_CALL_TIMEOUT_SECONDS = 360L

private val geminiHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(GEMINI_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(GEMINI_WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(GEMINI_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(GEMINI_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .build()
}

// Network and Failover Logic
suspend fun callGeminiWithFailover(
    context: Context,
    freeKey: String,
    paidKey: String,
    freeModel: GeminiModel,
    paidModel: GeminiModel,
    tryFreeFirst: Boolean,
    prompt: String,
    images: List<Uri>,
    onStatusUpdate: (String) -> Unit
): GeminiExecutionResult = withContext(Dispatchers.IO) {
    val inlineDataList = images.map { uri ->
        ensureActive()
        val base64Data = processAndCompressImage(context, uri)
        JSONObject().apply {
            put("mime_type", "image/jpeg")
            put("data", base64Data)
        }
    }

    ensureActive()
    val canTryFree = tryFreeFirst && freeKey.isNotBlank()

    if (canTryFree) {
        try {
            val items = executeGeminiRequest(freeKey, freeModel.apiUrl, prompt, inlineDataList)
            return@withContext GeminiExecutionResult(items, usedPaidTier = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (paidKey.isNotBlank()) {
                withContext(Dispatchers.Main) {
                    onStatusUpdate("Free Tier unavailable (${e.message ?: e.javaClass.simpleName}). Retrying with Paid Tier (${paidModel.displayName})...")
                }
                val items = executeGeminiRequest(paidKey, paidModel.apiUrl, prompt, inlineDataList)
                return@withContext GeminiExecutionResult(items, usedPaidTier = true)
            } else {
                throw e
            }
        }
    } else if (paidKey.isNotBlank()) {
        val items = executeGeminiRequest(paidKey, paidModel.apiUrl, prompt, inlineDataList)
        return@withContext GeminiExecutionResult(items, usedPaidTier = true)
    } else if (freeKey.isNotBlank()) {
        val items = executeGeminiRequest(freeKey, freeModel.apiUrl, prompt, inlineDataList)
        return@withContext GeminiExecutionResult(items, usedPaidTier = false)
    } else {
        throw Exception("No API key provided. Please configure an API key.")
    }
}

suspend fun executeGeminiRequest(
    apiKey: String,
    apiUrl: String,
    prompt: String,
    inlineDataList: List<JSONObject>
): List<NutritionItem> {
    val partsArray = JSONArray()

    val systemInstruction = """
        You are an expert nutrition calculator. Analyze all attached images (nutrition labels, meal plates, ingredients) and the user note.
        1. If a label is present, prioritize its exact macro numbers and scale them to the portion described or seen. If no label is present, search the internet for nutrition information, and prioritize sources from the manufacturer, store, or restaurant indicated in the user note or in an attached image. For example, foods from Costco should prioritize nutrition information sourced from costco.com if no nutrition label is provided.
        2. If estimating meals, use plate scale cues and standard cooked food densities.
        3. Extract the food name, numeric quantity, and unit of measure (e.g., 'g', 'oz', 'servings', 'portion', 'order', 'pieces').
        4. Return strictly valid JSON. If multiple foods or dishes are mentioned or seen, return a JSON array containing an object for each food item. If a single food is logged, you may return a single object or an array of one item.
        Format:
        [
          {
            "food_name": "Food name",
            "quantity": 1.0,
            "unit": "serving",
            "calories": 0.0,
            "protein_g": 0.0,
            "carbs_g": 0.0,
            "fat_g": 0.0,
            "fiber_g": 0.0
          }
        ]
    """.trimIndent()

    partsArray.put(JSONObject().put("text", "$systemInstruction\nUser Note: $prompt"))

    for (inlineData in inlineDataList) {
        partsArray.put(JSONObject().put("inline_data", inlineData))
    }

    val requestBodyJson = JSONObject().apply {
        put("contents", JSONArray().put(JSONObject().put("parts", partsArray)))
        put("generationConfig", JSONObject().apply {
            put("response_mime_type", "application/json")
        })
    }

    val request = Request.Builder()
        .url("$apiUrl?key=$apiKey")
        .addHeader("X-Server-Timeout", GEMINI_READ_TIMEOUT_SECONDS.toString())
        .post(requestBodyJson.toString().toRequestBody("application/json".toMediaType()))
        .build()

    val call = geminiHttpClient.newCall(request)
    val responseBody = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation {
            call.cancel()
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val body = response.use { res ->
                        val text = res.body.string().ifBlank {
                            throw Exception("Empty response from Gemini")
                        }
                        if (!res.isSuccessful) {
                            throw Exception("HTTP ${res.code}: $text")
                        }
                        text
                    }
                    if (continuation.isActive) {
                        continuation.resume(body)
                    }
                } catch (e: Exception) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }
            }
        })
    }

    val root = JSONObject(responseBody)
    var textContent = root.getJSONArray("candidates")
        .getJSONObject(0)
        .getJSONObject("content")
        .getJSONArray("parts")
        .getJSONObject(0)
        .getString("text")
        .trim()

    // Strip markdown code fences if present
    if (textContent.startsWith("```json")) {
        textContent = textContent.removePrefix("```json").trim()
    }
    if (textContent.startsWith("```")) {
        textContent = textContent.removePrefix("```").trim()
    }
    if (textContent.endsWith("```")) {
        textContent = textContent.removeSuffix("```").trim()
    }

    val jsonArray = if (textContent.startsWith("[")) {
        JSONArray(textContent)
    } else {
        JSONArray().apply { put(JSONObject(textContent)) }
    }

    val resultList = mutableListOf<NutritionItem>()
    for (i in 0 until jsonArray.length()) {
        val obj = jsonArray.getJSONObject(i)
        resultList.add(
            NutritionItem(
                name = obj.optString("food_name", "Logged Food"),
                quantity = formatNumber(obj.optDouble("quantity", 1.0)),
                unit = obj.optString("unit", "serving"),
                calories = formatNumber(obj.optDouble("calories", 0.0)),
                protein = formatNumber(obj.optDouble("protein_g", 0.0)),
                carbs = formatNumber(obj.optDouble("carbs_g", 0.0)),
                fat = formatNumber(obj.optDouble("fat_g", 0.0)),
                fiber = formatNumber(obj.optDouble("fiber_g", 0.0))
            )
        )
    }

    return resultList
}

fun buildNutritionRecord(
    recordId: String? = null,
    foodName: String,
    calories: Double,
    protein: Double,
    carbs: Double,
    fat: Double,
    fiber: Double,
    date: LocalDate,
    time: LocalTime,
    mealSelection: MealSelection
): NutritionRecord {
    val localDateTime = LocalDateTime.of(date, time)
    val instant = localDateTime.atZone(ZoneId.systemDefault()).toInstant()
    val zoneOffset = ZoneId.systemDefault().rules.getOffset(instant)

    // Custom meal schedule:
    // 07:00-13:59 Breakfast | 14:00-18:59 Lunch | 19:00-23:59 Dinner | Else Snack
    val mealTypeInt = if (mealSelection == MealSelection.AUTO) {
        when (time.hour) {
            in 7..13 -> MealType.MEAL_TYPE_BREAKFAST
            in 14..18 -> MealType.MEAL_TYPE_LUNCH
            in 19..23 -> MealType.MEAL_TYPE_DINNER
            else -> MealType.MEAL_TYPE_SNACK
        }
    } else {
        mealSelection.healthConnectType
    }

    val metadata = if (!recordId.isNullOrBlank()) {
        Metadata.manualEntryWithId(id = recordId)
    } else {
        Metadata.manualEntry()
    }

    return NutritionRecord(
        name = foodName.ifBlank { "Logged Food" },
        energy = Energy.kilocalories(calories),
        protein = Mass.grams(protein),
        totalCarbohydrate = Mass.grams(carbs),
        totalFat = Mass.grams(fat),
        dietaryFiber = Mass.grams(fiber),
        startTime = instant.minusSeconds(60),
        endTime = instant,
        startZoneOffset = zoneOffset,
        endZoneOffset = zoneOffset,
        metadata = metadata,
        mealType = mealTypeInt
    )
}

class NutritionViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("gemini_prefs", Context.MODE_PRIVATE)

    var freeApiKey by mutableStateOf(
        prefs.getString("free_api_key", null) ?: prefs.getString("api_key", "") ?: ""
    )
        private set

    var paidApiKey by mutableStateOf(
        prefs.getString("paid_api_key", "") ?: ""
    )
        private set

    var freeTierModel by mutableStateOf(
        GeminiModel.fromId(prefs.getString("free_tier_model", null), GeminiModel.GEMINI_4_HELIUM)
    )
        private set

    var paidTierModel by mutableStateOf(
        GeminiModel.fromId(prefs.getString("paid_tier_model", null), GeminiModel.GEMINI_4_NEON)
    )
        private set

    var tryFreeTierFirst by mutableStateOf(
        prefs.getBoolean("try_free_tier_first", true)
    )
        private set

    var maxHistorySize by mutableIntStateOf(
        sanitizeMaxHistorySize(prefs.getInt("max_history_size", DEFAULT_MAX_HISTORY_SIZE))
    )
        private set

    var promptText by mutableStateOf("")
    val selectedImages = mutableStateListOf<Uri>()

    var tempCameraUriString by mutableStateOf<String?>(null)

    var selectedDate by mutableStateOf<LocalDate>(LocalDate.now())
    var selectedTime by mutableStateOf<LocalTime>(LocalTime.now())
    var selectedMeal by mutableStateOf(MealSelection.AUTO)

    val reviewItems = mutableStateListOf<NutritionItem>()

    val queryHistory = mutableStateListOf<QueryHistoryItem>().apply {
        addAll(trimHistoryToSize(loadHistory(prefs), maxHistorySize))
    }

    var historySearchQuery by mutableStateOf("")

    var activeHistoryId by mutableStateOf<String?>(null)

    var isAnalyzing by mutableStateOf(value = false)
        private set

    var isSubmitting by mutableStateOf(value = false)
        private set

    var statusMessage by mutableStateOf<String?>(null)

    fun updateFreeApiKey(key: String) {
        freeApiKey = key
        prefs.edit { putString("free_api_key", key) }
    }

    fun updatePaidApiKey(key: String) {
        paidApiKey = key
        prefs.edit { putString("paid_api_key", key) }
    }

    fun updateFreeTierModel(model: GeminiModel) {
        freeTierModel = model
        prefs.edit { putString("free_tier_model", model.id) }
    }

    fun updatePaidTierModel(model: GeminiModel) {
        paidTierModel = model
        prefs.edit { putString("paid_tier_model", model.id) }
    }

    fun updateTryFreeTierFirst(tryFree: Boolean) {
        tryFreeTierFirst = tryFree
        prefs.edit { putBoolean("try_free_tier_first", tryFree) }
    }

    fun updateMaxHistorySize(newSize: Int) {
        val sanitized = sanitizeMaxHistorySize(newSize)
        maxHistorySize = sanitized
        prefs.edit { putInt("max_history_size", sanitized) }
        if (queryHistory.size > sanitized) {
            trimQueryHistory()
            saveHistory(queryHistory.toList(), prefs)
        }
    }

    private fun trimQueryHistory() {
        while (queryHistory.size > maxHistorySize) {
            queryHistory.removeAt(queryHistory.lastIndex)
        }
    }

    fun addImage(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val persistentUri = saveImageToInternalStorage(getApplication(), uri)
            withContext(Dispatchers.Main) {
                if (!selectedImages.contains(persistentUri)) {
                    selectedImages.add(persistentUri)
                    syncActiveHistoryItems()
                }
            }
        }
    }

    fun removeImage(uri: Uri) {
        selectedImages.remove(uri)
    }

    fun resetToNew() {
        promptText = ""
        selectedImages.clear()
        activeHistoryId = null
        reviewItems.clear()
        statusMessage = null
    }

    fun setToNow() {
        selectedDate = LocalDate.now()
        selectedTime = LocalTime.now()
    }

    fun setToPreviousDayEndOfDay() {
        selectedDate = LocalDate.now().minusDays(1)
        selectedTime = LocalTime.of(23, 59)
    }

    fun selectHistoryItem(item: QueryHistoryItem) {
        activeHistoryId = item.id
        promptText = item.promptText
        selectedImages.clear()
        item.imageUris.forEach { uriStr ->
            try {
                selectedImages.add(uriStr.toUri())
            } catch (_: Exception) {}
        }
        reviewItems.clear()
        if (item.items.isNotEmpty()) {
            reviewItems.addAll(item.items)
        } else {
            // Fallback for older history entries created before item details were stored
            reviewItems.add(
                NutritionItem(
                    name = item.promptText.ifBlank { "Logged Food" },
                    quantity = "1",
                    unit = "portion",
                    calories = "0",
                    protein = "0",
                    carbs = "0",
                    fat = "0",
                    fiber = "0"
                )
            )
        }
        statusMessage = if (item.loggedRecordIds.isNotEmpty()) {
            "Loaded entry from history (${reviewItems.size} item(s), Logged in Google Health)"
        } else {
            "Loaded entry from history (${reviewItems.size} item(s))"
        }
    }

    fun deleteHistoryItem(
        healthConnectClient: HealthConnectClient?,
        item: QueryHistoryItem
    ) {
        viewModelScope.launch {
            if (item.loggedRecordIds.isNotEmpty()) {
                try {
                    healthConnectClient?.deleteRecords(
                        recordType = NutritionRecord::class,
                        recordIdsList = item.loggedRecordIds,
                        clientRecordIdsList = emptyList()
                    )
                } catch (_: Exception) {}
            }
            queryHistory.removeAll { it.id == item.id }
            if (activeHistoryId == item.id) {
                activeHistoryId = null
                reviewItems.clear()
            }
            saveHistory(queryHistory.toList(), prefs)
            statusMessage = "Deleted entry"
        }
    }

    fun clearHistory() {
        queryHistory.clear()
        historySearchQuery = ""
        saveHistory(emptyList(), prefs)
    }

    fun updateReviewItem(index: Int, item: NutritionItem) {
        if (index in reviewItems.indices) {
            reviewItems[index] = item
            syncActiveHistoryItems()
        }
    }

    fun deleteReviewItem(index: Int) {
        if (index in reviewItems.indices) {
            reviewItems.removeAt(index)
            syncActiveHistoryItems()
        }
    }

    fun addReviewItem() {
        reviewItems.add(
            NutritionItem(
                name = "New Item",
                quantity = "1",
                unit = "serving",
                calories = "0",
                protein = "0",
                carbs = "0",
                fat = "0",
                fiber = "0"
            )
        )
        syncActiveHistoryItems()
    }

    private fun syncActiveHistoryItems() {
        val targetId = activeHistoryId ?: return
        val idx = queryHistory.indexOfFirst { it.id == targetId }
        if (idx != -1) {
            queryHistory[idx] = queryHistory[idx].copy(
                promptText = promptText,
                imageUris = selectedImages.map { it.toString() },
                items = reviewItems.toList()
            )
            saveHistory(queryHistory.toList(), prefs)
        }
    }

    fun clearReviewItems() {
        reviewItems.clear()
        activeHistoryId = null
    }

    private var analysisJob: Job? = null

    fun stopAnalysis() {
        val job = analysisJob ?: return
        analysisJob = null
        isAnalyzing = false
        statusMessage = "Analysis stopped."
        job.cancel()
    }

    fun analyzeWithGemini() {
        if (isAnalyzing) return
        if (freeApiKey.isBlank() && paidApiKey.isBlank()) {
            statusMessage = "Enter at least one Gemini API key in Settings"
            return
        }
        if (selectedImages.isEmpty() && promptText.isBlank()) {
            statusMessage = "Attach an image or type a food description"
            return
        }

        statusMessage = if (tryFreeTierFirst && freeApiKey.isNotBlank()) {
            "Analyzing with ${freeTierModel.displayName} (trying Free tier)..."
        } else if (paidApiKey.isNotBlank()) {
            "Analyzing with ${paidTierModel.displayName} (using Paid tier)..."
        } else {
            "Analyzing with ${freeTierModel.displayName} (using Free tier)..."
        }

        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val executionResult = callGeminiWithFailover(
                    context = getApplication(),
                    freeKey = freeApiKey.trim(),
                    paidKey = paidApiKey.trim(),
                    freeModel = freeTierModel,
                    paidModel = paidTierModel,
                    tryFreeFirst = tryFreeTierFirst,
                    prompt = promptText,
                    images = selectedImages.toList(),
                    onStatusUpdate = { update -> statusMessage = update }
                )

                reviewItems.clear()
                reviewItems.addAll(executionResult.items)

                // Save submission to history (respecting configured maxHistorySize)
                val historyItem = QueryHistoryItem(
                    promptText = promptText,
                    imageUris = selectedImages.map { it.toString() },
                    items = executionResult.items
                )
                activeHistoryId = historyItem.id
                queryHistory.add(0, historyItem)
                trimQueryHistory()
                saveHistory(queryHistory.toList(), prefs)

                statusMessage = if (executionResult.usedPaidTier) {
                    if (tryFreeTierFirst && freeApiKey.isNotBlank()) {
                        "Free tier unavailable. Successfully retrieved ${executionResult.items.size} item(s) using Paid Tier (${paidTierModel.displayName})!"
                    } else {
                        "Successfully retrieved ${executionResult.items.size} item(s) using Paid Tier (${paidTierModel.displayName})!"
                    }
                } else {
                    "Successfully retrieved ${executionResult.items.size} item(s) using Free Tier (${freeTierModel.displayName})!"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                statusMessage = "Error: ${e.localizedMessage ?: e.javaClass.simpleName}"
            } finally {
                if (analysisJob === coroutineContext[Job]) {
                    isAnalyzing = false
                    analysisJob = null
                }
            }
        }
        analysisJob = job
        isAnalyzing = true
        job.start()
    }

    fun confirmAndLogToHealthConnect(
        healthConnectClient: HealthConnectClient?,
        nutritionPermissions: Set<String>,
        forceNewEntry: Boolean = false,
        onRequestPermissions: () -> Unit
    ) {
        viewModelScope.launch {
            isSubmitting = true

            if (healthConnectClient != null) {
                val granted = healthConnectClient.permissionController.getGrantedPermissions()
                if (!granted.containsAll(nutritionPermissions)) {
                    onRequestPermissions()
                    isSubmitting = false
                    return@launch
                }
            }

            try {
                val totalCal = reviewItems.sumOf { it.calories.toDoubleOrNull() ?: 0.0 }
                val totalP = reviewItems.sumOf { it.protein.toDoubleOrNull() ?: 0.0 }
                val totalC = reviewItems.sumOf { it.carbs.toDoubleOrNull() ?: 0.0 }
                val totalF = reviewItems.sumOf { it.fat.toDoubleOrNull() ?: 0.0 }

                if (forceNewEntry) {
                    activeHistoryId = null
                }

                if (healthConnectClient != null) {
                    val itemsToUpdate = if (forceNewEntry) emptyList() else reviewItems.filter { !it.recordId.isNullOrBlank() }
                    val itemsToInsert = if (forceNewEntry) reviewItems.map { it.copy(recordId = null) } else reviewItems.filter { it.recordId.isNullOrBlank() }

                    val updatedRecordIds = mutableListOf<String>()
                    val updatedItems = mutableListOf<NutritionItem>()

                    if (itemsToUpdate.isNotEmpty()) {
                        val recordsToUpdate = itemsToUpdate.map { itm ->
                            val formattedName = if (itm.quantity.isNotBlank() && itm.unit.isNotBlank()) {
                                "${itm.name} (${itm.quantity} ${itm.unit})"
                            } else {
                                itm.name
                            }

                            buildNutritionRecord(
                                recordId = itm.recordId,
                                foodName = formattedName,
                                calories = itm.calories.toDoubleOrNull() ?: 0.0,
                                protein = itm.protein.toDoubleOrNull() ?: 0.0,
                                carbs = itm.carbs.toDoubleOrNull() ?: 0.0,
                                fat = itm.fat.toDoubleOrNull() ?: 0.0,
                                fiber = itm.fiber.toDoubleOrNull() ?: 0.0,
                                date = selectedDate,
                                time = selectedTime,
                                mealSelection = selectedMeal
                            )
                        }
                        healthConnectClient.updateRecords(recordsToUpdate)
                        itemsToUpdate.forEach {
                            updatedItems.add(it)
                            it.recordId?.let { id -> updatedRecordIds.add(id) }
                        }
                    }

                    if (itemsToInsert.isNotEmpty()) {
                        val recordsToInsert = itemsToInsert.map { itm ->
                            val formattedName = if (itm.quantity.isNotBlank() && itm.unit.isNotBlank()) {
                                "${itm.name} (${itm.quantity} ${itm.unit})"
                            } else {
                                itm.name
                            }

                            buildNutritionRecord(
                                recordId = null,
                                foodName = formattedName,
                                calories = itm.calories.toDoubleOrNull() ?: 0.0,
                                protein = itm.protein.toDoubleOrNull() ?: 0.0,
                                carbs = itm.carbs.toDoubleOrNull() ?: 0.0,
                                fat = itm.fat.toDoubleOrNull() ?: 0.0,
                                fiber = itm.fiber.toDoubleOrNull() ?: 0.0,
                                date = selectedDate,
                                time = selectedTime,
                                mealSelection = selectedMeal
                            )
                        }
                        val response = healthConnectClient.insertRecords(recordsToInsert)
                        response.recordIdsList.forEachIndexed { idx, newId ->
                            updatedRecordIds.add(newId)
                            updatedItems.add(itemsToInsert[idx].copy(recordId = newId))
                        }
                    }

                    reviewItems.clear()
                    reviewItems.addAll(updatedItems)

                    if (forceNewEntry) {
                        val newHist = QueryHistoryItem(
                            promptText = promptText,
                            imageUris = selectedImages.map { it.toString() },
                            loggedRecordIds = updatedRecordIds,
                            items = updatedItems
                        )
                        activeHistoryId = newHist.id
                        queryHistory.add(0, newHist)
                        trimQueryHistory()
                        saveHistory(queryHistory.toList(), prefs)
                    } else {
                        updateHistoryWithLoggedRecords(updatedRecordIds, updatedItems)
                    }

                    statusMessage = if (forceNewEntry) {
                        "Logged ${updatedItems.size} item(s) as a NEW entry to Google Health!\nTotal: ${formatNumber(totalCal)} kcal (P:${formatNumber(totalP)}g, C:${formatNumber(totalC)}g, F:${formatNumber(totalF)}g)"
                    } else {
                        "Logged/Updated ${updatedItems.size} item(s) in Google Health!\nTotal: ${formatNumber(totalCal)} kcal (P:${formatNumber(totalP)}g, C:${formatNumber(totalC)}g, F:${formatNumber(totalF)}g)"
                    }
                } else {
                    statusMessage = "Calculated (Health Connect unavailable):\nTotal: ${formatNumber(totalCal)} kcal across ${reviewItems.size} item(s)"
                }
            } catch (e: Exception) {
                statusMessage = "Error: ${e.localizedMessage}"
            } finally {
                isSubmitting = false
            }
        }
    }

    fun deleteFromHealthConnect(
        healthConnectClient: HealthConnectClient?,
        historyItem: QueryHistoryItem? = null
    ) {
        viewModelScope.launch {
            isSubmitting = true
            try {
                val recordIdsToDelete = historyItem?.loggedRecordIds
                    ?: reviewItems.mapNotNull { it.recordId }.filter { it.isNotBlank() }

                if (recordIdsToDelete.isEmpty()) {
                    statusMessage = "No Health Connect records found to delete."
                    isSubmitting = false
                    return@launch
                }

                healthConnectClient?.deleteRecords(
                    recordType = NutritionRecord::class,
                    recordIdsList = recordIdsToDelete,
                    clientRecordIdsList = emptyList()
                )

                val unloggedReviewItems = reviewItems.map { it.copy(recordId = null) }
                reviewItems.clear()
                reviewItems.addAll(unloggedReviewItems)

                val targetId = historyItem?.id ?: activeHistoryId
                if (targetId != null) {
                    val idx = queryHistory.indexOfFirst { it.id == targetId }
                    if (idx != -1) {
                        val current = queryHistory[idx]
                        queryHistory[idx] = current.copy(
                            loggedRecordIds = emptyList(),
                            items = current.items.map { it.copy(recordId = null) }
                        )
                        saveHistory(queryHistory.toList(), prefs)
                    }
                }

                statusMessage = "Successfully deleted ${recordIdsToDelete.size} record(s) from Google Health!"
            } catch (e: Exception) {
                statusMessage = "Error deleting from Health Connect: ${e.localizedMessage}"
            } finally {
                isSubmitting = false
            }
        }
    }

    private fun updateHistoryWithLoggedRecords(
        recordIds: List<String>,
        loggedItems: List<NutritionItem>
    ) {
        val targetId = activeHistoryId ?: queryHistory.firstOrNull()?.id
        if (targetId != null) {
            val idx = queryHistory.indexOfFirst { it.id == targetId }
            if (idx != -1) {
                queryHistory[idx] = queryHistory[idx].copy(
                    loggedRecordIds = recordIds,
                    items = loggedItems
                )
            }
        } else {
            val newHist = QueryHistoryItem(
                promptText = promptText,
                imageUris = selectedImages.map { it.toString() },
                loggedRecordIds = recordIds,
                items = loggedItems
            )
            activeHistoryId = newHist.id
            queryHistory.add(0, newHist)
        }
        trimQueryHistory()
        saveHistory(queryHistory.toList(), prefs)
    }
}

@Composable
fun NutritionLoggerApp(
    viewModel: NutritionViewModel = viewModel()
) {
    var showSettings by rememberSaveable { mutableStateOf(value = false) }

    if (showSettings) {
        BackHandler {
            showSettings = false
        }
        SettingsScreen(
            viewModel = viewModel,
            onNavigateBack = { showSettings = false }
        )
    } else {
        NutritionLoggerScreen(
            viewModel = viewModel,
            onOpenSettings = { showSettings = true }
        )
    }
}

@Composable
fun SettingsScreen(
    viewModel: NutritionViewModel,
    onNavigateBack: () -> Unit
) {
    val scrollState = rememberScrollState()
    var historyLimitInput by remember(viewModel.maxHistorySize) {
        mutableStateOf(viewModel.maxHistorySize.toString())
    }
    val parsedLimit = historyLimitInput.toIntOrNull()
    val isLimitValid = parsedLimit != null && parsedLimit in MIN_HISTORY_SIZE..MAX_HISTORY_SIZE
    val isLimitChanged = isLimitValid && parsedLimit != viewModel.maxHistorySize

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(16.dp)
            .verticalScroll(scrollState)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onNavigateBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Gemini API & Models",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(8.dp))

        // Free API Key (Primary) + Model Selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            OutlinedTextField(
                value = viewModel.freeApiKey,
                onValueChange = { viewModel.updateFreeApiKey(it) },
                label = { Text("Free Tier API Key (Primary)") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            ModelDropdownButton(
                selectedModel = viewModel.freeTierModel,
                onModelSelected = { viewModel.updateFreeTierModel(it) }
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Paid API Key (Fallback) + Model Selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            OutlinedTextField(
                value = viewModel.paidApiKey,
                onValueChange = { viewModel.updatePaidApiKey(it) },
                label = { Text("Paid Tier API Key (Fallback if 503/Busy)") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            ModelDropdownButton(
                selectedModel = viewModel.paidTierModel,
                onModelSelected = { viewModel.updatePaidTierModel(it) }
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "Query History",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Currently storing ${viewModel.queryHistory.size} of up to ${viewModel.maxHistorySize} entries.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = historyLimitInput,
                onValueChange = { input ->
                    historyLimitInput = input.filter { it.isDigit() }
                },
                label = { Text("Max History Entries") },
                isError = !isLimitValid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (isLimitValid) {
                            viewModel.updateMaxHistorySize(parsedLimit)
                        }
                    }
                ),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (isLimitValid) {
                        viewModel.updateMaxHistorySize(parsedLimit)
                    }
                },
                enabled = isLimitChanged,
                modifier = Modifier.height(56.dp)
            ) {
                Text("Apply")
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        val helperText = when {
            !isLimitValid -> "Enter a number between $MIN_HISTORY_SIZE and $MAX_HISTORY_SIZE."
            isLimitChanged && parsedLimit < viewModel.queryHistory.size ->
                "Applying will remove the oldest ${viewModel.queryHistory.size - parsedLimit} stored entry(s)."
            else -> "Default is $DEFAULT_MAX_HISTORY_SIZE entries ($MIN_HISTORY_SIZE–$MAX_HISTORY_SIZE)."
        }
        Text(
            text = helperText,
            style = MaterialTheme.typography.labelSmall,
            color = if (!isLimitValid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(25, 50, 100, 200, 500).forEach { preset ->
                FilterChip(
                    selected = viewModel.maxHistorySize == preset,
                    onClick = {
                        historyLimitInput = preset.toString()
                        viewModel.updateMaxHistorySize(preset)
                    },
                    label = { Text(preset.toString()) }
                )
            }
        }
    }
}

@Composable
fun NutritionLoggerScreen(
    viewModel: NutritionViewModel = viewModel(),
    onOpenSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    val isHealthConnectAvailable = remember {
        HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    }
    val healthConnectClient = remember {
        if (isHealthConnectAvailable) HealthConnectClient.getOrCreate(context) else null
    }
    val nutritionPermissions = remember {
        setOf(HealthPermission.getWritePermission(NutritionRecord::class))
    }

    val requestPermissionsLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        if (granted.containsAll(nutritionPermissions)) {
            Toast.makeText(context, "Health Connect permissions granted", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Nutrition write permission denied", Toast.LENGTH_LONG).show()
        }
    }

    val takePhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success && (viewModel.tempCameraUriString != null)) {
            val uri = Uri.parse(viewModel.tempCameraUriString)
            viewModel.addImage(uri)
        }
    }

    val pickImagesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        uris.forEach { uri ->
            viewModel.addImage(uri)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding() // Ensures inputs/buttons remain inside safe touch boundaries
            .padding(16.dp)
            .verticalScroll(scrollState)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Gemini Food & Macro Logger",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = { viewModel.resetToNew() },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "New Entry",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("New")
            }
            IconButton(onClick = onOpenSettings) {
                Icon(
                    Icons.Default.Settings,
                    contentDescription = "Settings",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    viewModel.updateTryFreeTierFirst(!viewModel.tryFreeTierFirst)
                }
        ) {
            Checkbox(
                checked = viewModel.tryFreeTierFirst,
                onCheckedChange = { checked ->
                    viewModel.updateTryFreeTierFirst(checked)
                }
            )
            Text(
                text = "Try Free Tier API Key first",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Food Note Input
        OutlinedTextField(
            value = viewModel.promptText,
            onValueChange = { viewModel.promptText = it },
            label = { Text("Food Note / Instructions") },
            placeholder = { Text("e.g., 'Log 25g of this', '3 cooked breasts', 'Ate 2/3 of bowl'") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Photos Section
        Text(
            text = "Attached Photos (${viewModel.selectedImages.size})",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Camera Button
            OutlinedButton(
                onClick = {
                    val uri = createTempImageUri(context)
                    viewModel.tempCameraUriString = uri.toString()
                    takePhotoLauncher.launch(uri)
                },
                modifier = Modifier.size(90.dp),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(0.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = "Take Photo")
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Camera", style = MaterialTheme.typography.labelSmall)
                }
            }

            // Gallery Button
            OutlinedButton(
                onClick = {
                    pickImagesLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier.size(90.dp),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(0.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Pick Photos")
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Gallery", style = MaterialTheme.typography.labelSmall)
                }
            }

            // Thumbnails
            viewModel.selectedImages.forEach { uri ->
                Box(modifier = Modifier.size(90.dp)) {
                    Image(
                        painter = rememberAsyncImagePainter(
                            model = if (uri.scheme == "file") File(uri.path!!) else uri
                        ),
                        contentDescription = "Selected food photo",
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop
                    )
                    IconButton(
                        onClick = { viewModel.removeImage(uri) },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(24.dp)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Remove photo",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Query History Section
        var isHistoryExpanded by remember { mutableStateOf(false) }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { isHistoryExpanded = !isHistoryExpanded }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Recent Query History (${viewModel.queryHistory.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = { isHistoryExpanded = !isHistoryExpanded }) {
                Icon(
                    if (isHistoryExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (isHistoryExpanded) "Collapse History" else "Expand History"
                )
            }
        }

        if (isHistoryExpanded) {
            Spacer(modifier = Modifier.height(4.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    if (viewModel.queryHistory.isEmpty()) {
                        Text(
                            text = "No saved query history yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        OutlinedTextField(
                            value = viewModel.historySearchQuery,
                            onValueChange = { viewModel.historySearchQuery = it },
                            placeholder = { Text("Search prompts or food names...") },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Search,
                                    contentDescription = null
                                )
                            },
                            trailingIcon = {
                                if (viewModel.historySearchQuery.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.historySearchQuery = "" }) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Clear search"
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        val filteredHistory = filterQueryHistory(
                            viewModel.queryHistory,
                            viewModel.historySearchQuery
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            if (viewModel.historySearchQuery.isNotBlank()) {
                                Text(
                                    text = "Showing ${filteredHistory.size} of ${viewModel.queryHistory.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Spacer(modifier = Modifier.width(1.dp))
                            }
                            TextButton(onClick = { viewModel.clearHistory() }) {
                                Text("Clear History", color = MaterialTheme.colorScheme.error)
                            }
                        }

                        if (filteredHistory.isEmpty()) {
                            Text(
                                text = "No matching history entries.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        } else {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .heightIn(max = 280.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                filteredHistory.forEach { historyItem ->
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                viewModel.selectHistoryItem(historyItem)
                                                isHistoryExpanded = false
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                val noteText = historyItem.promptText.ifBlank { "Photo-only submission" }
                                                Text(
                                                    text = noteText,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                val foodNames = historyItem.items
                                                    .map { it.name.trim() }
                                                    .filter { it.isNotEmpty() }
                                                    .joinToString(", ")
                                                if (foodNames.isNotEmpty()) {
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                    Text(
                                                        text = foodNames,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    if (historyItem.loggedRecordIds.isNotEmpty()) {
                                                        Text(
                                                            text = "Logged in Health Connect • ",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                    if (historyItem.imageUris.isNotEmpty()) {
                                                        Icon(
                                                            Icons.Default.PhotoCamera,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(14.dp),
                                                            tint = MaterialTheme.colorScheme.outline
                                                        )
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        Text(
                                                            text = "${historyItem.imageUris.size} photo(s) • ",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.outline
                                                        )
                                                    }
                                                    val formattedTime = DateTimeFormatter.ofPattern("MMM d, h:mm a")
                                                        .format(
                                                            LocalDateTime.ofInstant(
                                                                Instant.ofEpochMilli(historyItem.timestamp),
                                                                ZoneId.systemDefault()
                                                            )
                                                        )
                                                    Text(
                                                        text = formattedTime,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.outline
                                                    )
                                                }
                                            }

                                            IconButton(
                                                onClick = {
                                                    viewModel.deleteHistoryItem(healthConnectClient, historyItem)
                                                }
                                            ) {
                                                Icon(
                                                    Icons.Default.DeleteOutline,
                                                    contentDescription = "Delete entry",
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Meal Selection
        Text(
            text = "Meal (Optional)",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MealSelection.entries.forEach { meal ->
                FilterChip(
                    selected = viewModel.selectedMeal == meal,
                    onClick = { viewModel.selectedMeal = meal },
                    label = { Text(meal.label) }
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Date & Time Selectors
        Text(
            text = "Date & Time (Optional)",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    DatePickerDialog(
                        context,
                        { _, y, m, d -> viewModel.selectedDate = LocalDate.of(y, m + 1, d) },
                        viewModel.selectedDate.year,
                        viewModel.selectedDate.monthValue - 1,
                        viewModel.selectedDate.dayOfMonth
                    ).show()
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.DateRange, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text(viewModel.selectedDate.format(DateTimeFormatter.ofPattern("MMM d")))
            }

            OutlinedButton(
                onClick = {
                    TimePickerDialog(
                        context,
                        { _, h, m -> viewModel.selectedTime = LocalTime.of(h, m) },
                        viewModel.selectedTime.hour,
                        viewModel.selectedTime.minute,
                        false
                    ).show()
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Schedule, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text(viewModel.selectedTime.format(DateTimeFormatter.ofPattern("h:mm a")))
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { viewModel.setToNow() },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Schedule, contentDescription = "Set to Now")
                Spacer(modifier = Modifier.width(4.dp))
                Text("Now")
            }

            OutlinedButton(
                onClick = { viewModel.setToPreviousDayEndOfDay() },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Bedtime, contentDescription = "Set to End of previous day")
                Spacer(modifier = Modifier.width(4.dp))
                Text("End of day")
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Primary Action: Analyze / Re-analyze + Stop
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = { viewModel.analyzeWithGemini() },
                modifier = Modifier.weight(1f),
                enabled = !viewModel.isAnalyzing && !viewModel.isSubmitting,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (viewModel.isAnalyzing) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Analyzing...")
                } else {
                    Icon(if (viewModel.reviewItems.isNotEmpty()) Icons.Default.Refresh else Icons.Default.Edit, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (viewModel.reviewItems.isNotEmpty()) "Re-analyze with Gemini" else "Analyze with Gemini")
                }
            }

            OutlinedButton(
                onClick = { viewModel.stopAnalysis() },
                enabled = viewModel.isAnalyzing,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Default.Stop, contentDescription = "Stop Analysis")
                Spacer(modifier = Modifier.width(4.dp))
                Text("Stop")
            }
        }

        // Multi-Item Review & Edit Section
        if (viewModel.reviewItems.isNotEmpty()) {
            Spacer(modifier = Modifier.height(20.dp))

            val totalCal = viewModel.reviewItems.sumOf { it.calories.toDoubleOrNull() ?: 0.0 }
            val totalP = viewModel.reviewItems.sumOf { it.protein.toDoubleOrNull() ?: 0.0 }
            val totalC = viewModel.reviewItems.sumOf { it.carbs.toDoubleOrNull() ?: 0.0 }
            val totalF = viewModel.reviewItems.sumOf { it.fat.toDoubleOrNull() ?: 0.0 }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Review & Edit Items (${viewModel.reviewItems.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "Total: ${formatNumber(totalCal)} kcal | P: ${formatNumber(totalP)}g | C: ${formatNumber(totalC)}g | F: ${formatNumber(totalF)}g",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    viewModel.reviewItems.forEachIndexed { index, item ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = item.name,
                                        onValueChange = { viewModel.updateReviewItem(index, item.copy(name = it)) },
                                        label = { Text("Food Name") },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )

                                    if (viewModel.reviewItems.size > 1) {
                                        IconButton(onClick = { viewModel.deleteReviewItem(index) }) {
                                            Icon(
                                                Icons.Default.DeleteOutline,
                                                contentDescription = "Delete Item",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = item.quantity,
                                        onValueChange = { viewModel.updateReviewItem(index, scaleItemByQuantity(item, it)) },
                                        label = { Text("Qty") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )

                                    OutlinedTextField(
                                        value = item.unit,
                                        onValueChange = { viewModel.updateReviewItem(index, item.copy(unit = it)) },
                                        label = { Text("Unit") },
                                        modifier = Modifier.weight(1.2f),
                                        singleLine = true
                                    )

                                    OutlinedTextField(
                                        value = item.calories,
                                        onValueChange = { viewModel.updateReviewItem(index, updateItemMacro(item, "calories", it)) },
                                        label = { Text("kcal") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = item.protein,
                                        onValueChange = { viewModel.updateReviewItem(index, updateItemMacro(item, "protein", it)) },
                                        label = { Text("P (g)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )

                                    OutlinedTextField(
                                        value = item.carbs,
                                        onValueChange = { viewModel.updateReviewItem(index, updateItemMacro(item, "carbs", it)) },
                                        label = { Text("C (g)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )

                                    OutlinedTextField(
                                        value = item.fat,
                                        onValueChange = { viewModel.updateReviewItem(index, updateItemMacro(item, "fat", it)) },
                                        label = { Text("F (g)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )

                                    OutlinedTextField(
                                        value = item.fiber,
                                        onValueChange = { viewModel.updateReviewItem(index, updateItemMacro(item, "fiber", it)) },
                                        label = { Text("Fib (g)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedButton(
                        onClick = { viewModel.addReviewItem() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Add Food Item")
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    val isLoggedToHealth = viewModel.reviewItems.any { !it.recordId.isNullOrBlank() }
                        || viewModel.queryHistory.find { it.id == viewModel.activeHistoryId }?.loggedRecordIds?.isNotEmpty() == true

                    Button(
                        onClick = {
                            viewModel.confirmAndLogToHealthConnect(
                                healthConnectClient = healthConnectClient,
                                nutritionPermissions = nutritionPermissions,
                                onRequestPermissions = { requestPermissionsLauncher.launch(nutritionPermissions) }
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !viewModel.isSubmitting
                    ) {
                        if (viewModel.isSubmitting) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Saving...")
                        } else {
                            Icon(
                                if (isLoggedToHealth) Icons.Default.CheckCircle else Icons.Default.Check,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (isLoggedToHealth) "Update in Google Health" else "Confirm & Log to Google Health")
                        }
                    }

                    if (isLoggedToHealth) {
                        Spacer(modifier = Modifier.height(8.dp))

                        ElevatedButton(
                            onClick = {
                                viewModel.confirmAndLogToHealthConnect(
                                    healthConnectClient = healthConnectClient,
                                    nutritionPermissions = nutritionPermissions,
                                    forceNewEntry = true,
                                    onRequestPermissions = { requestPermissionsLauncher.launch(nutritionPermissions) }
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !viewModel.isSubmitting
                        ) {
                            Icon(Icons.Default.PostAdd, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Log as New Entry to Google Health")
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        OutlinedButton(
                            onClick = {
                                viewModel.deleteFromHealthConnect(healthConnectClient)
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !viewModel.isSubmitting
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Delete Record from Google Health")
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedButton(
                        onClick = { viewModel.clearReviewItems() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Discard Estimate")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Status Card
        viewModel.statusMessage?.let { msg ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = msg,
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun ModelDropdownButton(
    selectedModel: GeminiModel,
    onModelSelected: (GeminiModel) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = Modifier.height(56.dp),
            shape = RoundedCornerShape(4.dp)
        ) {
            Text(
                text = selectedModel.shortLabel,
                maxLines = 1
            )
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = "Select Gemini model",
                modifier = Modifier.size(18.dp)
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            GeminiModel.entries.forEach { model ->
                DropdownMenuItem(
                    text = { Text(model.displayName) },
                    trailingIcon = if (model == selectedModel) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Selected",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        onModelSelected(model)
                        expanded = false
                    }
                )
            }
        }
    }
}