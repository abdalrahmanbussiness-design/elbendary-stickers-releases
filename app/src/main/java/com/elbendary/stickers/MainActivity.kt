package com.elbendary.stickers

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import com.elbendary.stickers.databinding.ActivityMainBinding
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var storage: StickerStorage
    private lateinit var adapter: StickerAdapter

    private var selectedSourceBitmap: Bitmap? = null
    private var recorder: MediaRecorder? = null
    private var isRecording = false
    private var recordedAudioFile: File? = null

    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            selectedSourceBitmap = decodeBitmap(uri)
            refreshPreview()
        }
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
        adapter = StickerAdapter(storage) { item ->
            storage.deleteSticker(item.fileName)
            refreshPackList()
        }

        binding.recyclerStickers.layoutManager = GridLayoutManager(this, 3)
        binding.recyclerStickers.adapter = adapter

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { refreshPreview() }
            override fun afterTextChanged(s: Editable?) {}
        }
        binding.inputTopText.addTextChangedListener(watcher)
        binding.inputBottomText.addTextChangedListener(watcher)

        binding.btnPickImage.setOnClickListener { pickImageLauncher.launch("image/*") }

        binding.btnRecordVoice.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                toggleRecording()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        binding.btnSaveSticker.setOnClickListener { saveCurrentSticker() }
        binding.btnAddToWhatsApp.setOnClickListener { sendPackToWhatsApp() }

        refreshPackList()
    }

    private fun decodeBitmap(uri: Uri): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = ImageDecoder.createSource(contentResolver, uri)
                ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                    decoder.isMutableRequired = true
                }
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
            binding.inputBottomText.text.toString()
        )
        binding.previewImage.setImageBitmap(rendered)
    }

    private fun saveCurrentSticker() {
        val src = selectedSourceBitmap
        if (src == null) {
            toast("اختار صورة الأول!")
            return
        }
        try {
            val rendered = storage.renderStickerBitmap(
                src,
                binding.inputTopText.text.toString(),
                binding.inputBottomText.text.toString()
            )
            storage.saveSticker(rendered)
            toast("اتحفظ الستيكر في باك البنداري ✅")
            refreshPackList()
        } catch (e: Exception) {
            toast(e.message ?: "حصل خطأ أثناء الحفظ")
        }
    }

    private fun refreshPackList() {
        val list = storage.listStickers()
        adapter.submitList(list)
        binding.txtPackCount.text = "باك البنداري (${list.size} / 30)"
    }

    private fun toggleRecording() {
        if (!isRecording) {
            try {
                val file = File(filesDir, "voice_${System.currentTimeMillis()}.m4a")
                val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    MediaRecorder(this)
                } else {
                    @Suppress("DEPRECATION")
                    MediaRecorder()
                }
                rec.setAudioSource(MediaRecorder.AudioSource.MIC)
                rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                rec.setOutputFile(file.absolutePath)
                rec.prepare()
                rec.start()
                recorder = rec
                recordedAudioFile = file
                isRecording = true
                binding.btnRecordVoice.text = "إيقاف ⏹️"
                binding.txtAudioStatus.text = "جاري التسجيل... اتكلم دلوقتي 🎙️"
            } catch (e: Exception) {
                toast("فشل تشغيل المايك")
            }
        } else {
            try {
                recorder?.stop()
                recorder?.release()
            } catch (e: Exception) {}
            recorder = null
            isRecording = false
            binding.btnRecordVoice.text = "سجّل صوت 🎙️"
            binding.txtAudioStatus.text = "تم حفظ الصوت: ${recordedAudioFile?.name ?: ""}"
        }
    }

    private fun sendPackToWhatsApp() {
        val count = storage.listStickers().size
        if (count < 3) {
            toast("لازم تضيف 3 ستيكرات على الأقل عشان واتساب يقبل الباك (دلوقتي $count)")
            return
        }
        val intent = Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK").apply {
            putExtra("sticker_pack_id", PackMeta.IDENTIFIER)
            putExtra("sticker_pack_authority", BuildConfig.CONTENT_PROVIDER_AUTHORITY)
            putExtra("sticker_pack_name", PackMeta.NAME)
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
        try {
            recorder?.release()
        } catch (e: Exception) {}
    }
}
