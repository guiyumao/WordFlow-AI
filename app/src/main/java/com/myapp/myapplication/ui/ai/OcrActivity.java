package com.myapp.myapplication.ui.ai;

import android.Manifest;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.data.remote.dto.AiDtos;
import com.myapp.myapplication.data.repository.AIRepository;
import com.myapp.myapplication.databinding.ActivityOcrBinding;

import java.util.ArrayList;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.myapp.myapplication.core.theme.ThemeManager;

/**
 * Offline ML Kit OCR word scanner with user-editable text and AI context confirmation.
 */
public class OcrActivity extends AppCompatActivity {

    /** Function words that should never be offered as "new words" when scanning a passage. */
    private static final Set<String> STOPWORDS = new HashSet<>(Arrays.asList(
            "the", "and", "for", "are", "was", "were", "been", "being", "has", "have", "had",
            "does", "did", "done", "will", "would", "can", "could", "should", "may", "might",
            "must", "shall", "not", "nor", "but", "yet", "than", "that", "this", "these",
            "those", "there", "their", "them", "they", "then", "with", "from", "into", "onto",
            "upon", "over", "under", "about", "above", "after", "again", "against", "before",
            "below", "between", "during", "through", "while", "where", "when", "which", "what",
            "whose", "whom", "who", "why", "how", "all", "any", "both", "each", "few", "more",
            "most", "other", "some", "such", "only", "own", "same", "too", "very", "just",
            "also", "because", "however", "therefore", "thus", "hence", "within", "without",
            "your", "yours", "our", "ours", "his", "her", "hers", "its", "she", "him", "you",
            "one", "two", "per", "via", "etc"
    ));

    private ActivityOcrBinding binding;
    private AIRepository aiRepository;
    private TextRecognizer recognizer;
    private File capturedPhoto;
    private String activePackId = "KAOYAN_1";
    private String candidatePackId = "KAOYAN_1";
    private String analyzedText = "";
    private final List<AiDtos.ContextAnalysisItem> analyzedItems = new ArrayList<>();
    private final List<CheckBox> checkBoxes = new ArrayList<>();

    private final ActivityResultLauncher<String> cameraPermLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(),
            granted -> {
                if (granted) launchCamera();
                else Toast.makeText(this, "未授予相机权限，可使用相册选图", Toast.LENGTH_SHORT).show();
            }
    );

    private final ActivityResultLauncher<Uri> cameraLauncher = registerForActivityResult(
            new ActivityResultContracts.TakePicture(),
            saved -> {
                File photo = capturedPhoto;
                capturedPhoto = null;
                if (photo != null) {
                    if (saved) runOcrOnUri(photoUri(photo));
                    photo.delete();
                }
            }
    );

    private final ActivityResultLauncher<String> galleryLauncher = registerForActivityResult(
            new ActivityResultContracts.GetContent(),
            this::runOcrOnUri
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityOcrBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootOcr, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        WordFlowApp app = (WordFlowApp) getApplication();
        aiRepository = app.getAiRepository();
        app.getReviewRepository().observeLearningPlan().observe(this, plan -> {
            if (plan != null) activePackId = plan.activePackId;
        });
        if (savedInstanceState != null) {
            String filename = savedInstanceState.getString("capture_filename");
            if (filename != null) capturedPhoto = new File(new File(getCacheDir(), "ocr"), filename);
        }
        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);

        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnTakePhoto.setOnClickListener(v -> {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                launchCamera();
            } else {
                cameraPermLauncher.launch(Manifest.permission.CAMERA);
            }
        });
        binding.btnPickGallery.setOnClickListener(v -> galleryLauncher.launch("image/*"));
        binding.btnExtractUnknown.setOnClickListener(v -> extractCandidates());
        binding.btnOcrAiContext.setOnClickListener(v -> analyzeCheckedWords());
        binding.btnConfirmAddWordbook.setOnClickListener(v -> confirmAndSaveWords());
    }

    private void launchCamera() {
        try {
            File captures = new File(getCacheDir(), "ocr");
            if (!captures.isDirectory() && !captures.mkdirs()) throw new IOException("OCR cache unavailable");
            capturedPhoto = File.createTempFile("capture-", ".jpg", captures);
            cameraLauncher.launch(photoUri(capturedPhoto));
        } catch (IOException | android.content.ActivityNotFoundException error) {
            if (capturedPhoto != null) capturedPhoto.delete();
            capturedPhoto = null;
            Toast.makeText(this, "无法开启相机，可改用相册选图。", Toast.LENGTH_SHORT).show();
        }
    }

    private Uri photoUri(File photo) {
        return FileProvider.getUriForFile(this, getPackageName() + ".files", photo);
    }

    private void runOcrOnUri(Uri uri) {
        if (uri == null) return;
        try {
            InputImage image = InputImage.fromFilePath(this, uri);
            processImage(image);
        } catch (Exception e) {
            Toast.makeText(this, "图片读取失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void processImage(InputImage image) {
        recognizer.process(image)
                .addOnSuccessListener(text -> {
                    String raw = text.getText();
                    if (raw.trim().isEmpty()) {
                        Toast.makeText(this, "未识别到英文文本，请重试", Toast.LENGTH_SHORT).show();
                    } else {
                        binding.etOcrText.setText(raw);
                    }
                })
                .addOnFailureListener(e ->
                        Toast.makeText(this, "OCR 识别失败: " + e.getMessage(), Toast.LENGTH_SHORT).show()
                );
    }

    private void extractCandidates() {
        String fullText = binding.etOcrText.getText().toString();
        int left = binding.etOcrText.getSelectionStart();
        int right = binding.etOcrText.getSelectionEnd();
        String text = (left >= 0 && right >= 0 && left != right
                ? fullText.substring(Math.min(left, right), Math.max(left, right)) : fullText).trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "请先识别或输入英文文本", Toast.LENGTH_SHORT).show();
            return;
        }
        Set<String> tokens = new LinkedHashSet<>();
        Matcher m = Pattern.compile("[A-Za-z]{3,}(?:['-][A-Za-z]+)*").matcher(text);
        while (m.find() && tokens.size() < 20) {
            String token = m.group().toLowerCase(Locale.ROOT);
            if (STOPWORDS.contains(token)) {
                continue;
            }
            tokens.add(token);
        }
        if (tokens.isEmpty()) {
            Toast.makeText(this, "未提取到有效英文单词", Toast.LENGTH_SHORT).show();
            return;
        }

        candidatePackId = activePackId;
        analyzedText = text;
        binding.btnExtractUnknown.setEnabled(false);
        aiRepository.findUnknownWordDetails(new ArrayList<>(tokens), candidatePackId, items -> {
            if (isFinishing() || isDestroyed()) return;
            binding.btnExtractUnknown.setEnabled(true);
            if (items.isEmpty()) {
                binding.layoutOcrResults.setVisibility(View.GONE);
                Toast.makeText(this, "未发现陌生词汇", Toast.LENGTH_SHORT).show();
                return;
            }
            Set<String> chosen = new LinkedHashSet<>();
            for (var item : items) chosen.add(item.word);
            renderAnalyzedWords(items, chosen);
        });
    }

    private void analyzeCheckedWords() {
        Set<String> chosen = new LinkedHashSet<>();
        for (int i = 0; i < checkBoxes.size(); i++) {
            if (checkBoxes.get(i).isChecked()) chosen.add(analyzedItems.get(i).word);
        }
        if (chosen.isEmpty()) return;
        binding.btnOcrAiContext.setEnabled(false);
        binding.btnExtractUnknown.setEnabled(false);
        String snippet = analyzedText.substring(0, Math.min(4000, analyzedText.length()));
        aiRepository.analyzeOcrWords(snippet, new ArrayList<>(chosen)).observe(this, result -> {
            if (result.status == Resource.Status.LOADING) return;
            binding.btnOcrAiContext.setEnabled(true);
            binding.btnExtractUnknown.setEnabled(true);
            if (result.status == Resource.Status.SUCCESS && result.data != null && result.data.analyses != null) {
                if (!Boolean.FALSE.equals(result.data.isPreview)) {
                    binding.tvOcrWordsHint.setText(R.string.ocr_context_preview_hint);
                    return;
                }
                binding.tvOcrWordsHint.setText("勾选需要加入生词本的词汇（确认后入库）：");
                var updated = new ArrayList<>(analyzedItems);
                for (var remote : result.data.analyses) {
                    if (remote == null || !chosen.contains(remote.word)) continue;
                    for (int i = 0; i < updated.size(); i++) {
                        if (remote.word.equals(updated.get(i).word)) updated.set(i, remote);
                    }
                }
                renderAnalyzedWords(updated, chosen);
            } else if (result.status == Resource.Status.ERROR) {
                Toast.makeText(this, result.message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void renderAnalyzedWords(List<AiDtos.ContextAnalysisItem> items, Set<String> chosen) {
        analyzedItems.clear();
        analyzedItems.addAll(items);
        checkBoxes.clear();
        binding.containerOcrWords.removeAllViews();
        binding.layoutOcrResults.setVisibility(View.VISIBLE);

        for (AiDtos.ContextAnalysisItem item : items) {
            CheckBox cb = new CheckBox(this);
            cb.setChecked(chosen.contains(item.word));
            cb.setText(item.word + "  [" + item.pos + "]  " + item.contextMeaningZh);
            cb.setTextColor(themeColor(R.attr.wfTextPrimary));
            cb.setPadding(0, 8, 0, 8);
            checkBoxes.add(cb);
            binding.containerOcrWords.addView(cb);
        }
    }

    private void confirmAndSaveWords() {
        List<AiDtos.ContextAnalysisItem> selected = new ArrayList<>();
        for (int i = 0; i < checkBoxes.size() && i < analyzedItems.size(); i++) {
            if (checkBoxes.get(i).isChecked()) {
                selected.add(analyzedItems.get(i));
            }
        }
        if (selected.isEmpty()) {
            Toast.makeText(this, "请至少勾选一个单词", Toast.LENGTH_SHORT).show();
            return;
        }
        binding.btnConfirmAddWordbook.setEnabled(false);
        aiRepository.saveConfirmedOcrWordsToWordbook(selected, candidatePackId, () -> {
            Toast.makeText(this, "已将 " + selected.size() + " 个生词加入生词本与复习队列", Toast.LENGTH_SHORT).show();
            finish();
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (capturedPhoto != null) outState.putString("capture_filename", capturedPhoto.getName());
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (recognizer != null) recognizer.close();
    }

    private int themeColor(int attr) {
        return com.myapp.myapplication.core.theme.ThemeManager.color(this, attr);
    }
}
