package com.example.myapplication

import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.example.myapplication.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.URL
import javax.net.ssl.HttpsURLConnection

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private var speechRecognizer: SpeechRecognizer? = null
    private var isRecording = false
    private var targetLangCode = "es"
    private var targetLangLabel = "Spanish"
    private var targetLangFlag = "🇪🇸"

    private val languages = listOf(
        Language("es", "Spanish",    "🇪🇸"),
        Language("fr", "French",     "🇫🇷"),
        Language("de", "German",     "🇩🇪"),
        Language("ja", "Japanese",   "🇯🇵"),
        Language("zh", "Chinese",    "🇨🇳"),
        Language("vi", "Vietnamese", "🇻🇳"),
        Language("ar", "Arabic",     "🇸🇦"),
        Language("pt", "Portuguese", "🇧🇷"),
        Language("ko", "Korean",     "🇰🇷"),
        Language("it", "Italian",    "🇮🇹"),
    )

    companion object {
        private const val MIC_PERMISSION_CODE = 101
        private const val LIBRE_URL   = "https://libretranslate.com/translate"
        private const val MYMEMORY_URL = "https://api.mymemory.translated.net/get"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupUI()
        setupSpeechRecognizer()
        requestMicPermissionIfNeeded()
    }

    // ─── UI Setup ─────────────────────────────────────────────────────────────

    private fun setupUI() {
        // Mic button
        binding.micButton.setOnClickListener {
            if (isRecording) stopRecording() else startRecording()
        }

        // Language selector
        binding.layoutTargetLang.setOnClickListener { showLanguageBottomSheet() }

        // Update header subtitle
        updateLangDisplay()
    }

    private fun updateLangDisplay() {
        binding.tvTargetFlag.text  = targetLangFlag
        binding.tvTargetName.text  = targetLangLabel
        binding.tvAppSubtitle.text = "Speech · EN → $targetLangFlag $targetLangLabel"
        binding.tvTransLangLabel.text = "$targetLangFlag ${targetLangLabel.uppercase()}"
    }

    // ─── Language Bottom Sheet ─────────────────────────────────────────────────

    private fun showLanguageBottomSheet() {
        val dialog = BottomSheetDialog(this, R.style.BottomSheetTheme)
        val sheetView = layoutInflater.inflate(R.layout.bottom_sheet_language, null)
        dialog.setContentView(sheetView)

        val grid = sheetView.findViewById<GridLayout>(R.id.langGrid)
        grid.removeAllViews()

        languages.forEach { lang ->
            val itemView = layoutInflater.inflate(R.layout.item_language, grid, false)
            itemView.findViewById<TextView>(R.id.tvLangFlag).text  = lang.flag
            itemView.findViewById<TextView>(R.id.tvLangName).text  = lang.label
            val checkmark = itemView.findViewById<TextView>(R.id.tvCheckmark)
            checkmark.visibility = if (lang.code == targetLangCode) View.VISIBLE else View.GONE
            if (lang.code == targetLangCode) itemView.setBackgroundResource(R.drawable.bg_lang_option_selected)

            itemView.setOnClickListener {
                targetLangCode  = lang.code
                targetLangLabel = lang.label
                targetLangFlag  = lang.flag
                updateLangDisplay()
                // Re-translate current spoken text if present
                val spoken = binding.tvOriginalText.tag as? String
                if (!spoken.isNullOrBlank()) translateText(spoken)
                dialog.dismiss()
            }
            grid.addView(itemView)
        }

        sheetView.findViewById<Button>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    // ─── Speech Recognition ────────────────────────────────────────────────────

    private fun setupSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showError("Speech recognition not available on this device.")
            return
        }
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                setRecordingState(true)
            }
            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull() ?: return
                showSpokenText(text)
                translateText(text)
                setRecordingState(false)
            }
            override fun onPartialResults(partial: Bundle?) {
                val matches = partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull() ?: return
                showSpokenText(text)
            }
            override fun onError(error: Int) {
                val msg = when (error) {
                    SpeechRecognizer.ERROR_AUDIO           -> "Audio recording error"
                    SpeechRecognizer.ERROR_NO_MATCH        -> "No speech detected"
                    SpeechRecognizer.ERROR_NETWORK         -> "Network error"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission denied"
                    else                                   -> "Speech error ($error)"
                }
                showError(msg)
                setRecordingState(false)
            }
            override fun onBeginningOfSpeech()             {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech()                   { setRecordingState(false) }
            override fun onEvent(type: Int, params: Bundle?) {}
            override fun onRmsChanged(rmsdB: Float)        {}
        })
    }

    private fun startRecording() {
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            requestMicPermissionIfNeeded(); return
        }
        val intent = android.content.Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        clearTexts()
        speechRecognizer?.startListening(intent)
    }

    private fun stopRecording() {
        speechRecognizer?.stopListening()
        setRecordingState(false)
    }

    private fun setRecordingState(recording: Boolean) {
        isRecording = recording
        binding.micButton.isSelected = recording
        binding.tvMicLabel.text = if (recording) "● RECORDING" else "TAP TO SPEAK"
        binding.tvMicLabel.setTextColor(
            ContextCompat.getColor(this, if (recording) R.color.text_red else R.color.text_dim)
        )
        binding.micRippleOuter.isActivated = recording
    }

    // ─── Translation ───────────────────────────────────────────────────────────

    private fun translateText(text: String) {
        if (text.isBlank()) return
        showTranslating(true)

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { doTranslate(text, targetLangCode) }
            showTranslating(false)
            if (result != null) showTranslation(result)
            else showError("Translation failed. Check your connection.")
        }
    }

    private fun doTranslate(text: String, target: String): String? {
        // 1. Try LibreTranslate
        return try {
            val url  = URL(LIBRE_URL)
            val conn = url.openConnection() as HttpsURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.doOutput = true
            val body = """{"q":"$text","source":"en","target":"$target","format":"text"}"""
            OutputStreamWriter(conn.outputStream).use { it.write(body) }
            if (conn.responseCode == 200) {
                val resp = conn.inputStream.bufferedReader().readText()
                JSONObject(resp).getString("translatedText")
            } else null
        } catch (_: Exception) {
            // 2. Fallback: MyMemory
            try {
                val encoded = java.net.URLEncoder.encode(text, "UTF-8")
                val url  = URL("$MYMEMORY_URL?q=$encoded&langpair=en|$target")
                val resp = url.readText()
                JSONObject(resp).getJSONObject("responseData").getString("translatedText")
            } catch (_: Exception) { null }
        }
    }

    // ─── View Helpers ──────────────────────────────────────────────────────────

    private fun clearTexts() {
        binding.tvOriginalText.text = getString(R.string.listening_placeholder)
        binding.tvOriginalText.setTextColor(ContextCompat.getColor(this, R.color.text_dimmer))
        binding.tvOriginalText.tag = null
        binding.tvTranslatedText.text = ""
        binding.tvTranslatedPlaceholder.visibility = View.VISIBLE
        binding.tvTranslatedText.visibility = View.GONE
        binding.progressTranslating.visibility = View.GONE
        binding.tvTranslatingLabel.visibility = View.GONE
        binding.errorBox.visibility = View.GONE
    }

    private fun showSpokenText(text: String) {
        binding.tvOriginalText.text = text
        binding.tvOriginalText.tag  = text
        binding.tvOriginalText.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
    }

    private fun showTranslating(show: Boolean) {
        binding.progressTranslating.visibility  = if (show) View.VISIBLE else View.GONE
        binding.tvTranslatingLabel.visibility   = if (show) View.VISIBLE else View.GONE
        binding.tvTranslatedText.visibility     = if (show) View.GONE    else View.VISIBLE
        binding.tvTranslatedPlaceholder.visibility = View.GONE
    }

    private fun showTranslation(text: String) {
        binding.tvTranslatedText.text = text
        binding.tvTranslatedText.visibility = View.VISIBLE
        binding.tvTranslatedPlaceholder.visibility = View.GONE
    }

    private fun showError(msg: String) {
        binding.errorBox.visibility = View.VISIBLE
        binding.tvErrorText.text    = "⚠️  $msg"
    }

    // ─── Permission ────────────────────────────────────────────────────────────

    private fun requestMicPermissionIfNeeded() {
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                this, arrayOf(android.Manifest.permission.RECORD_AUDIO), MIC_PERMISSION_CODE
            )
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (code == MIC_PERMISSION_CODE && results.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            showError("Microphone permission is required.")
        }
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        super.onDestroy()
    }
}