package com.joshuajhill.googlehealthlogger

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import coil.compose.rememberAsyncImagePainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Force dark status bar icons and text on light background
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true

        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    NutritionLoggerScreen()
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

data class GeminiExecutionResult(
    val json: JSONObject,
    val usedPaidTier: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NutritionLoggerScreen() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val prefs = remember { context.getSharedPreferences("gemini_prefs", Context.MODE_PRIVATE) }
    // Migrate legacy 'api_key' to 'free_api_key' if present
    var freeApiKey by remember {
        mutableStateOf(prefs.getString("free_api_key", null) ?: prefs.getString("api_key", "") ?: "")
    }
    var paidApiKey by remember {
        mutableStateOf(prefs.getString("paid_api_key", "") ?: "")
    }

    var promptText by remember { mutableStateOf("") }
    val selectedImages = remember { mutableStateListOf<Uri>() }

    var tempCameraUriString by rememberSaveable { mutableStateOf<String?>(null) }

    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var selectedTime by remember { mutableStateOf(LocalTime.now()) }
    var selectedMeal by remember { mutableStateOf(MealSelection.AUTO) }

    // Review & Edit state
    var hasReviewData by remember { mutableStateOf(false) }
    var reviewFoodName by remember { mutableStateOf("") }
    var reviewQuantity by remember { mutableStateOf("") }
    var reviewUnit by remember { mutableStateOf("") }
    var reviewCalories by remember { mutableStateOf("") }
    var reviewProtein by remember { mutableStateOf("") }
    var reviewCarbs by remember { mutableStateOf("") }
    var reviewFat by remember { mutableStateOf("") }
    var reviewFiber by remember { mutableStateOf("") }

    var isAnalyzing by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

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
        if (success && tempCameraUriString != null) {
            val uri = Uri.parse(tempCameraUriString)
            if (!selectedImages.contains(uri)) {
                selectedImages.add(uri)
            }
        }
    }

    val pickImagesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris ->
        uris.forEach { uri ->
            if (!selectedImages.contains(uri)) {
                selectedImages.add(uri)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(scrollState)
    ) {
        Text("Gemini Food & Macro Logger", style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = Modifier.height(12.dp))

        // Free API Key (Primary)
        OutlinedTextField(
            value = freeApiKey,
            onValueChange = {
                freeApiKey = it
                prefs.edit { putString("free_api_key", it) }
            },
            label = { Text("Free Tier API Key (Primary)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Paid API Key (Fallback)
        OutlinedTextField(
            value = paidApiKey,
            onValueChange = {
                paidApiKey = it
                prefs.edit { putString("paid_api_key", it) }
            },
            label = { Text("Paid Tier API Key (Fallback if 503/Busy)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Food Note Input
        OutlinedTextField(
            value = promptText,
            onValueChange = { promptText = it },
            label = { Text("Food Note / Instructions") },
            placeholder = { Text("e.g., 'Log 25g of this', '3 cooked breasts', 'Ate 2/3 of bowl'") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Photos Section
        Text("Attached Photos (${selectedImages.size})", style = MaterialTheme.typography.titleMedium)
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
                    tempCameraUriString = uri.toString()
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
            selectedImages.forEach { uri ->
                Box(modifier = Modifier.size(90.dp)) {
                    Image(
                        painter = rememberAsyncImagePainter(uri),
                        contentDescription = "Selected food photo",
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop
                    )
                    IconButton(
                        onClick = { selectedImages.remove(uri) },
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

        // Meal Selection
        Text("Meal (Optional)", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MealSelection.entries.forEach { meal ->
                FilterChip(
                    selected = selectedMeal == meal,
                    onClick = { selectedMeal = meal },
                    label = { Text(meal.label) }
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Date & Time Selectors
        Text("Date & Time (Optional)", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    DatePickerDialog(
                        context,
                        { _, y, m, d -> selectedDate = LocalDate.of(y, m + 1, d) },
                        selectedDate.year,
                        selectedDate.monthValue - 1,
                        selectedDate.dayOfMonth
                    ).show()
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.DateRange, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text(selectedDate.format(DateTimeFormatter.ofPattern("MMM d")))
            }

            OutlinedButton(
                onClick = {
                    TimePickerDialog(
                        context,
                        { _, h, m -> selectedTime = LocalTime.of(h, m) },
                        selectedTime.hour,
                        selectedTime.minute,
                        false
                    ).show()
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Schedule, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text(selectedTime.format(DateTimeFormatter.ofPattern("h:mm a")))
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Primary Action: Analyze / Re-analyze
        Button(
            onClick = {
                if (freeApiKey.isBlank() && paidApiKey.isBlank()) {
                    Toast.makeText(context, "Enter at least one Gemini API key", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                if (selectedImages.isEmpty() && promptText.isBlank()) {
                    Toast.makeText(context, "Attach an image or type a food description", Toast.LENGTH_SHORT).show()
                    return@Button
                }

                coroutineScope.launch {
                    isAnalyzing = true
                    statusMessage = "Analyzing with Gemini 3.8 Flash (trying Free tier)..."
                    try {
                        val executionResult = callGeminiWithFailover(
                            context = context,
                            freeKey = freeApiKey.trim(),
                            paidKey = paidApiKey.trim(),
                            prompt = promptText,
                            images = selectedImages,
                            onStatusUpdate = { update -> statusMessage = update }
                        )

                        val resultJson = executionResult.json
                        reviewFoodName = resultJson.optString("food_name", "Logged Food")
                        reviewQuantity = formatNumber(resultJson.optDouble("quantity", 1.0))
                        reviewUnit = resultJson.optString("unit", "serving")
                        reviewCalories = formatNumber(resultJson.optDouble("calories", 0.0))
                        reviewProtein = formatNumber(resultJson.optDouble("protein_g", 0.0))
                        reviewCarbs = formatNumber(resultJson.optDouble("carbs_g", 0.0))
                        reviewFat = formatNumber(resultJson.optDouble("fat_g", 0.0))
                        reviewFiber = formatNumber(resultJson.optDouble("fiber_g", 0.0))
                        hasReviewData = true

                        statusMessage = if (executionResult.usedPaidTier) {
                            "Free tier was busy/unavailable. Successfully retrieved using Paid Tier fallback!"
                        } else {
                            "Successfully retrieved using Free Tier!"
                        }
                    } catch (e: Exception) {
                        statusMessage = "Error: ${e.localizedMessage}"
                    } finally {
                        isAnalyzing = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !isAnalyzing && !isSubmitting
        ) {
            if (isAnalyzing) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Analyzing...")
            } else {
                Icon(if (hasReviewData) Icons.Default.Refresh else Icons.Default.Edit, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (hasReviewData) "Re-analyze with Gemini" else "Analyze with Gemini")
            }
        }

        // Review & Edit Card
        if (hasReviewData) {
            Spacer(modifier = Modifier.height(20.dp))

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Review & Edit Nutrition Info",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "Verify or adjust values before writing to Health Connect:",
                        style = MaterialTheme.typography.bodySmall
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = reviewFoodName,
                            onValueChange = { reviewFoodName = it },
                            label = { Text("Food Name") },
                            modifier = Modifier.weight(2f),
                            singleLine = true
                        )

                        OutlinedTextField(
                            value = reviewQuantity,
                            onValueChange = { reviewQuantity = it },
                            label = { Text("Qty") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )

                        OutlinedTextField(
                            value = reviewUnit,
                            onValueChange = { reviewUnit = it },
                            label = { Text("Unit") },
                            modifier = Modifier.weight(1.2f),
                            singleLine = true
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = reviewCalories,
                            onValueChange = { reviewCalories = it },
                            label = { Text("Calories (kcal)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )

                        OutlinedTextField(
                            value = reviewProtein,
                            onValueChange = { reviewProtein = it },
                            label = { Text("Protein (g)") },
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
                            value = reviewCarbs,
                            onValueChange = { reviewCarbs = it },
                            label = { Text("Carbs (g)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )

                        OutlinedTextField(
                            value = reviewFat,
                            onValueChange = { reviewFat = it },
                            label = { Text("Fat (g)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )

                        OutlinedTextField(
                            value = reviewFiber,
                            onValueChange = { reviewFiber = it },
                            label = { Text("Fiber (g)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Confirm and Log Button
                    Button(
                        onClick = {
                            coroutineScope.launch {
                                isSubmitting = true

                                if (healthConnectClient != null) {
                                    val granted = healthConnectClient.permissionController.getGrantedPermissions()
                                    if (!granted.containsAll(nutritionPermissions)) {
                                        requestPermissionsLauncher.launch(nutritionPermissions)
                                        isSubmitting = false
                                        return@launch
                                    }
                                }

                                try {
                                    val formattedName = if (reviewQuantity.isNotBlank() && reviewUnit.isNotBlank()) {
                                        "$reviewFoodName ($reviewQuantity $reviewUnit)"
                                    } else {
                                        reviewFoodName
                                    }

                                    val record = buildNutritionRecord(
                                        foodName = formattedName,
                                        calories = reviewCalories.toDoubleOrNull() ?: 0.0,
                                        protein = reviewProtein.toDoubleOrNull() ?: 0.0,
                                        carbs = reviewCarbs.toDoubleOrNull() ?: 0.0,
                                        fat = reviewFat.toDoubleOrNull() ?: 0.0,
                                        fiber = reviewFiber.toDoubleOrNull() ?: 0.0,
                                        date = selectedDate,
                                        time = selectedTime,
                                        mealSelection = selectedMeal
                                    )

                                    if (healthConnectClient != null) {
                                        healthConnectClient.insertRecords(listOf(record))
                                        val cal = record.energy?.inKilocalories?.toInt() ?: 0
                                        val p = record.protein?.inGrams?.toInt() ?: 0
                                        val c = record.totalCarbohydrate?.inGrams?.toInt() ?: 0
                                        val f = record.totalFat?.inGrams?.toInt() ?: 0
                                        statusMessage = "Logged to Google Health:\n${record.name} — $cal kcal (P:${p}g, C:${c}g, F:${f}g)"

                                        // Reset inputs and close review card
                                        selectedImages.clear()
                                        promptText = ""
                                        hasReviewData = false
                                    } else {
                                        val cal = record.energy?.inKilocalories?.toInt() ?: 0
                                        statusMessage = "Calculated (Health Connect unavailable):\n${record.name} — $cal kcal"
                                    }
                                } catch (e: Exception) {
                                    statusMessage = "Error: ${e.localizedMessage}"
                                } finally {
                                    isSubmitting = false
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isSubmitting
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Saving...")
                        } else {
                            Icon(Icons.Default.Check, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Confirm & Log to Google Health")
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedButton(
                        onClick = { hasReviewData = false },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Discard Estimate")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Status Card
        statusMessage?.let { msg ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = msg, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

// Helpers
fun formatNumber(value: Double): String {
    return if (value % 1.0 == 0.0) {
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

// Network and Failover Logic
suspend fun callGeminiWithFailover(
    context: Context,
    freeKey: String,
    paidKey: String,
    prompt: String,
    images: List<Uri>,
    onStatusUpdate: (String) -> Unit
): GeminiExecutionResult = withContext(Dispatchers.IO) {
    // 1. Process and compress all images once in memory
    val inlineDataList = images.map { uri ->
        val base64Data = processAndCompressImage(context, uri)
        JSONObject().apply {
            put("mime_type", "image/jpeg")
            put("data", base64Data)
        }
    }

    // 2. Attempt Free Tier first if present
    if (freeKey.isNotBlank()) {
        try {
            val result = executeGeminiRequest(freeKey, prompt, inlineDataList)
            return@withContext GeminiExecutionResult(result, usedPaidTier = false)
        } catch (e: Exception) {
            // Check if we can fail over to Paid Tier
            if (paidKey.isNotBlank()) {
                withContext(Dispatchers.Main) {
                    onStatusUpdate("Free Tier unavailable (${e.message}). Retrying with Paid Tier...")
                }
                val result = executeGeminiRequest(paidKey, prompt, inlineDataList)
                return@withContext GeminiExecutionResult(result, usedPaidTier = true)
            } else {
                throw e
            }
        }
    } else if (paidKey.isNotBlank()) {
        val result = executeGeminiRequest(paidKey, prompt, inlineDataList)
        return@withContext GeminiExecutionResult(result, usedPaidTier = true)
    } else {
        throw Exception("No API key provided. Please configure an API key.")
    }
}

fun executeGeminiRequest(
    apiKey: String,
    prompt: String,
    inlineDataList: List<JSONObject>
): JSONObject {
    val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    val partsArray = JSONArray()

    val systemInstruction = """
        You are an expert nutrition calculator. Analyze all attached images (nutrition labels, meal plates, ingredients) and the user note.
        1. If a label is present, prioritize its exact macro numbers and scale them to the portion described or seen. If no label is present, search the internet for nutrition information, and prioritize sources from the manufacturer, store, or restaurant indicated in the user note or in an attached image. For example, foods from Costco should prioritize nutrition information sourced from costco.com if no nutrition label is provided. 
        2. If estimating meals, use plate scale cues and standard cooked food densities.
        3. Extract the food name, the estimated or user-specified numeric quantity, and the unit of measure (e.g., 'g', 'oz', 'servings', 'pieces', 'cups').
        4. Return strictly a JSON object with this format:
        {
         "food_name": "Base food name without quantity",
         "quantity": 20.0,
         "unit": "grams",
         "calories": 0.0,
         "protein_g": 0.0,
         "carbs_g": 0.0,
         "fat_g": 0.0,
         "fiber_g": 0.0
        }
    """.trimIndent()

    partsArray.put(JSONObject().put("text", "$systemInstruction\nUser Note: $prompt"))

    for (inlineData in inlineDataList) {
        partsArray.put(JSONObject().put("inline_data", inlineData))
    }

    val thinkingConfig = JSONObject().apply {
        // 1024 tokens allows full spatial estimation + macro math verification
        // Set to 0 to disable thinking, or up to 2048 for maximum depth
        put("thinking_budget", 1024)
    }

    val requestBodyJson = JSONObject().apply {
        put("contents", JSONArray().put(JSONObject().put("parts", partsArray)))
        put("generationConfig", JSONObject().apply {
            put("response_mime_type", "application/json")
            put("thinking_config", thinkingConfig)
        })
    }

    val request = Request.Builder()
        .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent?key=$apiKey")
        .post(requestBodyJson.toString().toRequestBody("application/json".toMediaType()))
        .build()

    val response = client.newCall(request).execute()
    val responseBody = response.body.string().ifBlank {
        throw Exception("Empty response from Gemini")
    }
    if (!response.isSuccessful) {
        throw Exception("HTTP ${response.code}: $responseBody")
    }

    val root = JSONObject(responseBody)
    val textContent = root.getJSONArray("candidates")
        .getJSONObject(0)
        .getJSONObject("content")
        .getJSONArray("parts")
        .getJSONObject(0)
        .getString("text")

    return JSONObject(textContent)
}

fun buildNutritionRecord(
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
        metadata = androidx.health.connect.client.records.metadata.Metadata.manualEntry(),
        mealType = mealTypeInt
    )
}