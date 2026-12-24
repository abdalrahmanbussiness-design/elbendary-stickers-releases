package com.elbendary.stickers

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.GridLayoutManager
import com.elbendary.stickers.databinding.ActivityMainBinding
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var storage: StickerStorage
    private lateinit var adapter: StickerAdapter

    private var packs = mutableListOf<StickerPackMeta>()
    private var currentPack: StickerPackMeta? = null

    private var selectedSourceBitmap: Bitmap? = null
    private var selectedVideoUri: Uri? = null
    private var videoDurationMs: Long = 0L
    private var trimStartMs: Long = 0L
    private var trimEndMs: Long = 5000L

    private var pendingAudioFile: File? = null
    private var recorder: MediaRecorder? = null
    private var isRecording = false
    private var player: MediaPlayer? = null

    private val prefs by lazy { getSharedPreferences("elbendary_prefs", MODE_PRIVATE) }

    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            selectedVideoUri = null
            binding.videoScrubContainer.visibility = View.GONE
            selectedSourceBitmap = decodeBitmap(uri)
            refreshPreview()
        }
    }

    private val pickVideoLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) loadVideo(uri)
    }

    private val pickAudioLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) copyCustomAudio(uri)
    }

    private val micPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) toggleRecording() else toast("محتاجين صلاحية المايك لتسجيل الصوت")
    }

    private val addPackLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            toast("مبروك! الباك اتضاف لواتساب 🎉")
        } else {
            val err = result.data?.getStringExtra("validation_error")
            if (!err.isNullOrBlank()) toast(err)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        storage = StickerStorage(this)
        adapter = StickerAdapter(
            storage = storage,
            onDelete = delete@{ item ->
                val pid = currentPack?.id ?: return@delete
                storage.deleteSticker(pid, item)
                refreshPackList()
            },
            onAudioTap = audioTap@{ item ->
                val pid = currentPack?.id ?: return@audioTap
                val af = item.audioFileName ?: return@audioTap
                val file = storage.getFile(pid, af)
                if (file.exists()) showAudioActionsDialog(file)
            }
        )

        binding.recyclerStickers.layoutManager = GridLayoutManager(this, 3)
        binding.recyclerStickers.adapter = adapter
        setupPackSpinner()

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { refreshPreview() }
            override fun afterTextChanged(s: Editable?) {}
        }
        binding.inputTopText.addTextChangedListener(watcher)
        binding.inputBottomText.addTextChangedListener(watcher)
        binding.chkWhiteBorder.setOnCheckedChangeListener { _, _ -> refreshPreview() }

        binding.btnNewPack.setOnClickListener { showCreatePackDialog() }
        binding.btnPickImage.setOnClickListener { pickImageLauncher.launch("image/*") }
        binding.btnPickVideo.setOnClickListener { pickVideoLauncher.launch("video/*") }
        binding.btnFetchLink.setOnClickListener { showLinkDialog("") }
        binding.btnServerSettings.setOnClickListener { showServerSettingsDialog() }
        binding.btnPickAudio.setOnClickListener { pickAudioLauncher.launch("audio/*") }
        binding.btnPreviewAudio.setOnClickListener { pendingAudioFile?.let { playAudio(it) } }
        binding.btnReExtractAudio.setOnClickListener { selectedVideoUri?.let { extractRangeAudio(it) } }

        val scrubListener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser || selectedVideoUri == null || videoDurationMs <= 0L) return
                trimStartMs = (videoDurationMs * binding.seekStart.progress) / 100L
                trimEndMs = (videoDurationMs * binding.seekEnd.progress) / 100L
                if (trimEndMs <= trimStartMs + 500L) {
                    trimEndMs = (trimStartMs + 3000L).coerceAtMost(videoDurationMs)
                }
                if (seekBar == binding.seekStart) {
                    extractVideoFrame(selectedVideoUri!!, trimStartMs)
                }
                updateTrimLabel()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }
        binding.seekStart.setOnSeekBarChangeListener(scrubListener)
        binding.seekEnd.setOnSeekBarChangeListener(scrubListener)

        binding.btnRecordVoice.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                toggleRecording()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        binding.btnSaveSticker.setOnClickListener { saveCurrentSticker() }
        binding.btnAddToWhatsApp.setOnClickListener { sendPackToWhatsApp() }

        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val type = intent.type ?: return
        when {
            type.startsWith("image/") -> {
                val uri = getSharedStream(intent) ?: return
                selectedVideoUri = null
                binding.videoScrubContainer.visibility = View.GONE
                selectedSourceBitmap = decodeBitmap(uri)
                refreshPreview()
            }
            type.startsWith("video/") -> {
                val uri = getSharedStream(intent) ?: return
                loadVideo(uri)
            }
            type == "text/plain" -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                val urlMatch = Regex("https?://\\S+").find(sharedText)?.value ?: sharedText
                showLinkDialog(urlMatch)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun getSharedStream(intent: Intent): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }

    private fun showServerSettingsDialog() {
        val current = prefs.getString("yt_server_url", "") ?: ""
        val input = EditText(this).apply {
            hint = "https://your-server.onrender.com"
            setText(current)
        }
        AlertDialog.Builder(this)
            .setTitle("رابط سيرفر التحميل (yt-dlp)")
            .setMessage("ارفع مجلد server المرفق على Render أو جهازك وحط الرابط هنا:")
            .setView(input)
            .setPositiveButton("حفظ") { _, _ ->
                val url = input.text.toString().trim().trimEnd('/')
                prefs.edit().putString("yt_server_url", url).apply()
                toast("تم حفظ رابط السيرفر ✅")
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showLinkDialog(prefill: String) {
        val server = prefs.getString("yt_server_url", "")?.trim()?.trimEnd('/') ?: ""
        if (server.isBlank()) {
            toast("حط رابط سيرفر yt-dlp الأول من زرار ⚙️")
            showServerSettingsDialog()
            return
        }
        val input = EditText(this).apply {
            hint = "الصق رابط يوتيوب / فيسبوك / انستجرام / تيك توك"
            setText(prefill)
        }
        AlertDialog.Builder(this)
            .setTitle("تحميل فيديو من لينك 🔗")
            .setView(input)
            .setPositiveButton("تحميل وقص") { _, _ ->
                val link = input.text.toString().trim()
                if (link.startsWith("http")) downloadVideoFromServer(server, link)
                else toast("اللينك غير صالح")
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun downloadVideoFromServer(serverUrl: String, videoUrl: String) {
        toast("جاري تحميل الفيديو من السيرفر... ⏳")
        binding.txtAudioStatus.text = "جاري تحميل الفيديو من اللينك..."
        Thread {
            try {
                val endpoint = URL("$serverUrl/download")
                val conn = (endpoint.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                    connectTimeout = 20_000
                    readTimeout = 90_000
                }
                val body = JSONObject().put("url", videoUrl).toString().toByteArray(Charsets.UTF_8)
                conn.outputStream.use { it.write(body) }

                if (conn.responseCode != 200) throw RuntimeException("HTTP ${conn.responseCode}")
                val dir = File(filesDir, "downloads").apply { mkdirs() }
                val outFile = File(dir, "social_${System.currentTimeMillis()}.mp4")
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output -> input.copyTo(output) }
                }
                conn.disconnect()

                runOnUiThread {
                    toast("اتحمّل الفيديو! جاهز للقص 🎬")
                    loadVideo(Uri.fromFile(outFile))
                }
            } catch (e: Exception) {
                runOnUiThread {
                    binding.txtAudioStatus.text = "فشل التحميل من السيرفر"
                    toast("فشل التحميل: تأكد من رابط السيرفر والإنترنت")
                }
            }
        }.start()
    }

    private fun setupPackSpinner(selectId: String? = null) {
        packs = storage.listPacks()
        val names = packs.map { it.name }
        val spinnerAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, names)
        spinnerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerPacks.adapter = spinnerAdapter

        val idx = if (selectId != null) packs.indexOfFirst { it.id == selectId }.coerceAtLeast(0) else 0
        currentPack = packs.getOrNull(idx)
        binding.spinnerPacks.setSelection(idx)

        binding.spinnerPacks.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                currentPack = packs.getOrNull(position)
                refreshPackList()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        refreshPackList()
    }

    private fun showCreatePackDialog() {
        val input = EditText(this).apply { hint = "مثلاً: مواقف الشغل / ردود الصحاب" }
        AlertDialog.Builder(this)
            .setTitle("إنشاء باك جديد")
            .setView(input)
            .setPositiveButton("إنشاء") { _, _ ->
                val meta = storage.createPack(input.text.toString())
                setupPackSpinner(meta.id)
                toast("اتعمل باك: ${meta.name}")
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun updateTrimLabel() {
        val s = String.format(Locale.US, "%.1f", trimStartMs / 1000.0)
        val e = String.format(Locale.US, "%.1f", trimEndMs / 1000.0)
        binding.txtVideoTime.text = "الفريم: $s ث | قص الصوت: $s - $e ث"
    }

    private fun loadVideo(uri: Uri) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(this, uri)
            val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            videoDurationMs = durStr?.toLongOrNull() ?: 0L
            trimStartMs = 0L
            trimEndMs = videoDurationMs.coerceAtMost(10_000L)
            selectedVideoUri = uri

            binding.seekStart.progress = 0
            binding.seekEnd.progress = if (videoDurationMs > 0L) ((trimEndMs * 100L) / videoDurationMs).toInt().coerceIn(5, 100) else 100
            binding.videoScrubContainer.visibility = View.VISIBLE
            updateTrimLabel()

            val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (frame != null) {
                selectedSourceBitmap = frame.copy(Bitmap.Config.ARGB_8888, true)
                refreshPreview()
            }
            extractRangeAudio(uri)
        } catch (e: Exception) {
            toast("مش قادر أفتح الفيديو ده")
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    private fun extractRangeAudio(uri: Uri) {
        val extracted = AudioExtractor.extractAudioFromVideo(this, uri, trimStartMs, trimEndMs)
        if (extracted != null) {
            pendingAudioFile = extracted
            val s = String.format(Locale.US, "%.1f", trimStartMs / 1000.0)
            val e = String.format(Locale.US, "%.1f", trimEndMs / 1000.0)
            binding.txtAudioStatus.text = "تم سحب الصوت ($s - $e ث) ✅"
            binding.btnPreviewAudio.visibility = View.VISIBLE
        } else {
            pendingAudioFile = null
            binding.txtAudioStatus.text = "الفيديو ملوش صوت (تقدر تضيف صوت من عندك)"
            binding.btnPreviewAudio.visibility = View.GONE
        }
    }

    private fun extractVideoFrame(uri: Uri, timeMs: Long) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(this, uri)
            val frame = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (frame != null) {
                selectedSourceBitmap = frame.copy(Bitmap.Config.ARGB_8888, true)
                refreshPreview()
            }
        } catch (_: Exception) {
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    private fun copyCustomAudio(uri: Uri) {
        try {
            val dir = File(filesDir, "audio").apply { mkdirs() }
            val out = File(dir, "custom_${System.currentTimeMillis()}.m4a")
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(out).use { output -> input.copyTo(output) }
            }
            pendingAudioFile = out
            binding.txtAudioStatus.text = "تم إضافة صوتك المخصص ✅"
            binding.btnPreviewAudio.visibility = View.VISIBLE
        } catch (e: Exception) {
            toast("فشل تحميل ملف الصوت")
        }
    }

    private fun playAudio(file: File) {
        try {
            player?.release()
            player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                start()
            }
        } catch (e: Exception) {
            toast("مش قادر يشغّل الصوت")
        }
    }

    private fun showAudioActionsDialog(audioFile: File) {
        AlertDialog.Builder(this)
            .setTitle("صوت الستيكر 🔊")
            .setItems(arrayOf("تشغيل الصوت", "مشاركة الصوت على واتساب")) { _, which ->
                if (which == 0) playAudio(audioFile) else shareAudioToWhatsApp(audioFile)
            }
            .show()
    }

    private fun shareAudioToWhatsApp(audioFile: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "${BuildConfig.APPLICATION_ID}.fileprovider", audioFile)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "audio/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "مشاركة صوت الستيكر"))
        } catch (e: Exception) {
            toast("مش قادر يشارك الصوت")
        }
    }

    private fun decodeBitmap(uri: Uri): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = ImageDecoder.createSource(contentResolver, uri)
                ImageDecoder.decodeBitmap(src) { decoder, _, _ -> decoder.isMutableRequired = true }
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.getBitmap(contentResolver, uri)
            }
        } catch (e: Exception) {
            toast("مش قادر أقرأ الصورة")
            null
        }
    }

    private fun refreshPreview() {
        val src = selectedSourceBitmap ?: return
        val rendered = storage.renderStickerBitmap(
            src,
            binding.inputTopText.text.toString(),
            binding.inputBottomText.text.toString(),
            binding.chkWhiteBorder.isChecked
        )
        binding.previewImage.setImageBitmap(rendered)
    }

    private fun saveCurrentSticker() {
        val pack = currentPack ?: return
        val src = selectedSourceBitmap
        if (src == null) {
            toast("اختار صورة أو فيديو الأول!")
            return
        }
        try {
            val rendered = storage.renderStickerBitmap(
                src,
                binding.inputTopText.text.toString(),
                binding.inputBottomText.text.toString(),
                binding.chkWhiteBorder.isChecked
            )
            storage.saveSticker(pack.id, rendered, pendingAudioFile)
            toast(if (pendingAudioFile != null) "اتحفظ الستيكر + الصوت ✅" else "اتحفظ الستيكر ✅")
            refreshPackList()
        } catch (e: Exception) {
            toast(e.message ?: "حصل خطأ أثناء الحفظ")
        }
    }

    private fun refreshPackList() {
        val pack = currentPack ?: return
        val list = storage.listStickers(pack.id)
        adapter.submitList(pack.id, list)
        binding.txtPackCount.text = "${pack.name} (${list.size} / 30)"
    }

    private fun toggleRecording() {
        if (!isRecording) {
            try {
                val dir = File(filesDir, "audio").apply { mkdirs() }
                val file = File(dir, "voice_${System.currentTimeMillis()}.m4a")
                @Suppress("DEPRECATION")
                val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this)
                else MediaRecorder()
                rec.setAudioSource(MediaRecorder.AudioSource.MIC)
                rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                rec.setOutputFile(file.absolutePath)
                rec.prepare()
                rec.start()
                recorder = rec
                pendingAudioFile = file
                isRecording = true
                binding.btnRecordVoice.text = "إيقاف ⏹️"
                binding.txtAudioStatus.text = "جاري التسجيل... اتكلم دلوقتي 🎙️"
                binding.btnPreviewAudio.visibility = View.GONE
            } catch (e: Exception) {
                toast("فشل تشغيل المايك")
            }
        } else {
            try {
                recorder?.stop()
                recorder?.release()
            } catch (_: Exception) {}
            recorder = null
            isRecording = false
            binding.btnRecordVoice.text = "سجّل صوت 🎙️"
            binding.txtAudioStatus.text = "تم تسجيل صوتك بنجاح ✅"
            binding.btnPreviewAudio.visibility = View.VISIBLE
        }
    }

    private fun sendPackToWhatsApp() {
        val pack = currentPack ?: return
        val count = storage.listStickers(pack.id).size
        if (count < 3) {
            toast("لازم تضيف 3 ستيكرات على الأقل في الباك (دلوقتي $count)")
            return
        }
        val intent = Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK").apply {
            putExtra("sticker_pack_id", pack.id)
            putExtra("sticker_pack_authority", BuildConfig.CONTENT_PROVIDER_AUTHORITY)
            putExtra("sticker_pack_name", pack.name)
        }
        try {
            addPackLauncher.launch(intent)
        } catch (e: Exception) {
            toast("تأكد إن واتساب متثبت على موبايلك")
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        try { recorder?.release() } catch (_: Exception) {}
        try { player?.release() } catch (_: Exception) {}
    }
}
