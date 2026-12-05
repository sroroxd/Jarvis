package de.art.jarvis;

import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.view.View;
import android.widget.LinearLayout;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.slider.Slider;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import de.art.jarvis.databinding.ActivitySettingsBinding;

/** Alle Einstellungen, übersichtlich in Gruppen. Änderungen gelten sofort. */
public class SettingsActivity extends AppCompatActivity {
    private static final String PREVIEW_TEXT = "Guten Abend, Sir. Alle Systeme sind einsatzbereit.";

    private ActivitySettingsBinding b;
    private Prefs prefs;
    /**
     * Gedächtnis, wie es zuletzt im Feld angezeigt wurde. Gespeichert wird das Feld nur, wenn Art es geändert
     * hat – sonst überschrieb das Verlassen der Einstellungen, was Jarvis sich inzwischen gemerkt hatte
     * („Jarvis, merk dir …“, während die Einstellungen offen sind).
     */
    private String shownMemory = "";

    private ElevenTts elevenPreview;
    private TextToSpeech previewTts;
    private boolean previewReady;
    private android.widget.EditText openAiKeyField;
    private com.google.android.material.materialswitch.MaterialSwitch openAiProviderSwitch;
    private android.widget.TextView openAiModeNote;
    private final java.util.Map<android.widget.TextView, CharSequence> providerTexts = new java.util.HashMap<>();
    private String previewEngine;
    private boolean voiceLimitsBound;
    private List<Voices.Engine> engines = new ArrayList<>();
    private List<Voice> voices = new ArrayList<>();

    private final ActivityResultLauncher<String> backupCreate =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"), this::onBackupCreated);
    private final ActivityResultLauncher<String[]> backupOpen =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onBackupOpened);
    private final ActivityResultLauncher<Intent> overlayLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
                updateOverlayWarning();
                refreshService();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        b = ActivitySettingsBinding.inflate(getLayoutInflater());
        setContentView(b.getRoot());
        prefs = new Prefs(this);
        b.toolbar.setNavigationOnClickListener(v -> {
            if (b.settingsDetail.getVisibility() == View.VISIBLE) showHub();
            else finish();
        });

        setupBrain();
        setupVoiceControl();
        setupVoice();
        setupDisplay();
        setupGame();
        setupWishes();
        setupAgent();
        setupBackup();
        setupOpenAi();
        showCredentialsError();
        b.versionText.setText("Blitzchen " + versionName());
        b.checkUpdate.setOnClickListener(v -> startActivity(new Intent(this, MainActivity.class)
                .putExtra("sucheupdate", true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        hideTicks(b.sliderSensitivity, b.sliderBargeIn, b.sliderPause, b.sliderCostLimit, b.sliderRate, b.sliderPitch,
                b.sliderOpenAiTokens, b.sliderElevenChars, b.sliderElevenSpeed, b.sliderElevenStability,
                b.sliderElevenSimilarity, b.sliderElevenStyle);
        b.testElevenKey.setOnClickListener(v -> probeKey(KeyProbe.ELEVEN_USER, "xi-api-key",
                b.elevenKeyField.getText() == null ? "" : b.elevenKeyField.getText().toString(), b.voiceResult));
        organizePages();
        wireHub();
        showHub();
        if ("sicherung".equals(getIntent().getStringExtra("seite"))) {
            showPage("Sicherung", b.cardBackup, b.memoryCard, b.wishesCard, b.agentCard);
        }
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (b.settingsDetail.getVisibility() == View.VISIBLE) showHub();
                else finish();
            }
        });
    }

    /** Ohne die Rasterpunkte wirken die Regler ruhiger. */
    @SuppressWarnings("deprecation")
    private static void hideTicks(Slider... sliders) {
        for (Slider s : sliders) s.setTickVisible(false);
    }

    // ---------------------------------------------------------------- Gehirn (KI)

    private void setupBrain() {
        b.keyField.setText(prefs.apiKey());
        b.keyLayout.setHelperText(prefs.apiKeyPreview());
        b.modelField.setText(prefs.rawModel());
        b.testKey.setOnClickListener(v -> testKey());
    }

    private void setupOpenAi() {
        if (!BuildConfig.OPENAI_TEST) return;
        b.keyLayout.setHint("Claude-API-Schlüssel (optional bei OpenAI)");
        b.testKey.setText("Claude-Schlüssel testen");
        android.widget.LinearLayout keys = (android.widget.LinearLayout) b.keyLayout.getParent();
        com.google.android.material.materialswitch.MaterialSwitch provider =
                new com.google.android.material.materialswitch.MaterialSwitch(this);
        openAiProviderSwitch = provider;
        provider.setId(R.id.openAiProvider);
        provider.setText("Anbieter: OpenAI Realtime");
        provider.setChecked(prefs.openAiSelected());
        b.providerHost.addView(provider);
        android.widget.TextView providerHint = new android.widget.TextView(this);
        providerHint.setText("Sprache und Bilder. Claude bleibt als zweiter Anbieter.");
        providerHint.setTextAppearance(android.R.style.TextAppearance_Material_Small);
        b.providerHost.addView(providerHint);
        com.google.android.material.textfield.TextInputLayout layout =
                new com.google.android.material.textfield.TextInputLayout(this);
        layout.setHint("OpenAI-API-Schlüssel (nur auf diesem Handy)");
        layout.setEndIconMode(com.google.android.material.textfield.TextInputLayout.END_ICON_PASSWORD_TOGGLE);
        openAiKeyField = new com.google.android.material.textfield.TextInputEditText(this);
        openAiKeyField.setId(R.id.openAiKeyInput);
        openAiKeyField.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        openAiKeyField.setSingleLine(true);
        openAiKeyField.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        openAiKeyField.setText(prefs.openAiKey());
        layout.addView(openAiKeyField);
        openAiKeyField.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        keys.addView(layout, keys.indexOfChild(b.keyLayout) + 1);
        android.widget.Button openAiTest = new android.widget.Button(this);
        openAiTest.setText("OpenAI-Schlüssel prüfen");
        openAiTest.setOnClickListener(v -> probeKey(KeyProbe.OPENAI_MODELS, "Authorization",
                "Bearer " + (openAiKeyField.getText() == null ? "" : openAiKeyField.getText().toString().trim()),
                b.keyResult));
        keys.addView(openAiTest, keys.indexOfChild(layout) + 1);
        android.widget.TextView note = new android.widget.TextView(this);
        openAiModeNote = note;
        b.providerHost.addView(note);
        provider.setOnCheckedChangeListener((button, on) -> {
            saveTextFields();
            prefs.setOpenAiSelected(on);
            if (!on && SpeechRoute.OPENAI.equals(prefs.voiceSystem())) {
                prefs.setVoiceSystem(prefs.elevenKey().isEmpty() ? SpeechRoute.LOCAL : SpeechRoute.ELEVEN);
            }
            applyProviderUi();
            refreshService();
            bindVoiceSystem();
            loadPreviewEngine(Voices.resolveEngine(this, prefs));
            if (!on) showWishes();
        });
        applyProviderUi();
    }

    /** Nur tatsächlich angebundene Funktionen anbieten; gespeicherte Einstellungen bleiben erhalten. */
    private void applyProviderUi() {
        if (!BuildConfig.OPENAI_TEST || openAiModeNote == null) return;
        boolean openAi = prefs.openAiSelected();
        int legacy = openAi ? View.GONE : View.VISIBLE;
        // Die Stimme bleibt sichtbar: sie ist vom Anbieter unabhängig.
        for (View view : new View[]{b.keyLayout, b.modelLayout, b.testKey, b.speechControlCard,
                b.wishesCard, b.agentCard, b.memoryCard, b.switchProactive, b.proactiveHint,
                b.switchGameThink, b.deepThinkingHint, b.metaHint, b.metaInfo, b.metaUpdate,
                b.switchFloatingJ, b.floatingHint}) view.setVisibility(legacy);
        if (openAi && prefs.credentialsError().isEmpty()) b.keyResult.setVisibility(View.GONE);
        openAiModeNote.setText(openAi
                ? "OpenAI Realtime, Modell " + RealtimeProtocol.MODEL + ". Stimme getrennt. Nach zehn Minuten neu antippen."
                : "Anbieter ist Claude. Die Stimme gilt unabhängig davon.");
        providerText(b.gameModeHint, true, "TFT-Regeln und Begriffe live per Stimme nachschlagen. Im Spielmodus keine Bildübertragung, Hintergrundsuche oder Zugempfehlung.");
        providerText(b.gameAutoHint, openAi, "Erkennt TFT im Vordergrund und schaltet die Spielmodus-Anzeige um. Die Sprachsitzung startest du am Kern. Braucht Nutzungsdatenzugriff; startet keine automatische Bildübertragung.");
        providerText(b.helpText, openAi, "• OpenAI-Schlüssel oben eintragen, OpenAI einschalten und den Kern auf dem Startbildschirm antippen.\n"
                + "• Die Stimme wählst du getrennt: OpenAI-Stimme, ElevenLabs oder die Handy-Stimme.\n"
                + "• Mikrofon freigeben, TFT öffnen und nach einer allgemeinen Regel oder einem Spielbegriff fragen.\n"
                + "• Bei unklar verstandenen Fragen soll Blitzchen kurz nachfragen. Für den Test nur eine Sprach-App gleichzeitig laufen lassen.\n"
                + "• Losreden unterbricht die Antwort. Antippen pausiert oder startet; lange drücken beendet die Sitzung.\n"
                + "• Keine feste Antwortzahl. Nach zehn Minuten pausiert der Test. Der Schlüssel bleibt gespeichert.\n"
                + "• Die Live-Nachschlagehilfe liest das Spielfeld nicht und empfiehlt keine Züge für die laufende Partie.\n"
                + "• Die Schaltfläche „Blitzchen beenden“ schließt Mikrofon und Verbindung. Der OpenAI-Modus braucht keinen GitHub- oder Claude-Schlüssel.");
        updateVoiceNote();
        applyVoiceVisibility();
        b.rowTalk.setVisibility(legacy);
        b.costClaude.setVisibility(legacy);
        updateOverlayWarning();
        refreshHub();
    }

    private void providerText(android.widget.TextView view, boolean openAi, String text) {
        if (!providerTexts.containsKey(view)) providerTexts.put(view, view.getText());
        view.setText(openAi ? text : providerTexts.get(view));
    }

    /** Kleine Testanfrage (kostet Bruchteile eines Cents) und zeigt das genaue Ergebnis. */
    private void testKey() {
        saveTextFields();
        if (prefs.apiKey().isEmpty()) {
            showResult(b.keyResult, "Bitte zuerst einen Schlüssel einfügen.");
            return;
        }
        showResult(b.keyResult, "Teste Schlüssel …");
        JSONArray messages = new JSONArray();
        try {
            messages.put(new JSONObject().put("role", "user").put("content", "Antworte nur mit: OK"));
        } catch (JSONException ignored) {
            return;
        }
        ClaudeClient.Callback cb = new ClaudeClient.Callback() {
            @Override
            public void onResult(String text) {
                showResult(b.keyResult, "✓ Schlüssel funktioniert (Modell " + prefs.model() + ").");
            }

            @Override
            public void onError(String message) {
                showResult(b.keyResult, "✗ " + message);
            }
        };
        new ClaudeClient().send(prefs.apiKey(), prefs.model(), "Test.", messages, cb);
    }

    // ---------------------------------------------------------------- Sprachsteuerung

    private void setupVoiceControl() {
        b.switchListen.setChecked(prefs.alwaysListen());
        b.switchListen.setOnCheckedChangeListener((v, on) -> {
            prefs.setAlwaysListen(on);
            refreshService();
        });

        setSlider(b.sliderSensitivity, prefs.sensitivity());
        b.sensitivityValue.setText(String.valueOf(prefs.sensitivity()));
        b.sliderSensitivity.setLabelFormatter(v -> String.valueOf(Math.round(v)));
        b.sliderSensitivity.addOnChangeListener((s, value, fromUser) -> {
            b.sensitivityValue.setText(String.valueOf(Math.round(value)));
            if (fromUser) prefs.setSensitivity(Math.round(value));
        });
        b.sliderSensitivity.addOnSliderTouchListener(onRelease(this::refreshService));

        b.switchEarcon.setChecked(prefs.earcon());
        b.switchEarcon.setOnCheckedChangeListener((v, on) -> prefs.setEarcon(on));
        b.switchBargeIn.setChecked(prefs.bargeIn());
        b.switchBargeIn.setOnCheckedChangeListener((v, on) -> {
            prefs.setBargeIn(on);
            refreshService();
        });
        b.switchEchoCall.setChecked(prefs.echoCallMode());
        b.switchEchoCall.setOnCheckedChangeListener((v, on) -> {
            prefs.setEchoCallMode(on);
            refreshService();
        });
        setSlider(b.sliderBargeIn, prefs.bargeInSensitivity());
        b.bargeInValue.setText(String.valueOf(prefs.bargeInSensitivity()));
        b.sliderBargeIn.setLabelFormatter(v -> String.valueOf(Math.round(v)));
        b.sliderBargeIn.addOnChangeListener((sl, value, fromUser) -> {
            b.bargeInValue.setText(String.valueOf(Math.round(value)));
            if (fromUser) prefs.setBargeInSensitivity(Math.round(value));
        });

        setSlider(b.sliderPause, prefs.pauseMs() / 1000f);
        b.pauseValue.setText(seconds(prefs.pauseMs() / 1000f));
        b.sliderPause.setLabelFormatter(this::seconds);
        b.sliderPause.addOnChangeListener((s, value, fromUser) -> {
            b.pauseValue.setText(seconds(value));
            if (fromUser) prefs.setPauseMs(Math.round(value * 1000));
        });

        setSlider(b.sliderCostLimit, prefs.costLimitCents() / 100f);
        b.costLimitValue.setText(dollars(prefs.costLimitCents() / 100f));
        b.sliderCostLimit.setLabelFormatter(this::dollars);
        b.sliderCostLimit.addOnChangeListener((s, value, fromUser) -> {
            b.costLimitValue.setText(dollars(value));
            if (fromUser) prefs.setCostLimitCents(Math.round(value * 100));
        });
    }

    /** „5 $“ oder „aus“ für die Tagesgrenze. */
    private String dollars(float value) {
        return value <= 0 ? "aus" : Math.round(value) + " $";
    }

    // ---------------------------------------------------------------- Stimme

    private void setupVoice() {
        elevenPreview = new ElevenTts(this);
        engines = Voices.engines(this);
        String active = Voices.resolveEngine(this, prefs);
        String[] labels = new String[Math.max(1, engines.size())];
        int selected = -1;
        for (int i = 0; i < engines.size(); i++) {
            labels[i] = engines.get(i).label;
            if (engines.get(i).pkg.equals(active)) selected = i;
        }
        if (engines.isEmpty()) labels[0] = "Systemstandard";
        b.engineDropdown.setSimpleItems(labels);
        b.engineDropdown.setText(selected >= 0 ? labels[selected] : labels[0], false);
        b.engineDropdown.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= engines.size()) return;
            String pkg = engines.get(position).pkg;
            if (pkg.equals(previewEngine)) return;
            prefs.setEngine(pkg);
            prefs.setVoiceName(""); // neue Engine → wieder automatisch wählen
            loadPreviewEngine(pkg);
        });

        setSlider(b.sliderRate, prefs.rate());
        setSlider(b.sliderPitch, prefs.pitch());
        b.rateValue.setText(decimal(prefs.rate()));
        b.pitchValue.setText(pitchText(prefs.pitch()));
        b.sliderRate.setLabelFormatter(this::decimal);
        b.sliderPitch.setLabelFormatter(this::decimal);
        b.sliderRate.addOnChangeListener((s, value, fromUser) -> {
            b.rateValue.setText(decimal(value));
            if (fromUser) prefs.setRate(value);
        });
        b.sliderPitch.addOnChangeListener((s, value, fromUser) -> {
            b.pitchValue.setText(pitchText(value));
            if (fromUser) prefs.setPitch(value);
        });

        b.elevenKeyField.setText(prefs.elevenKey());
        b.elevenVoiceField.setText(prefs.rawElevenVoice());
        b.elevenModelField.setText(prefs.rawElevenModel());
        bindVoiceSystem();
        bindElevenSliders();
        b.previewVoice.setOnClickListener(v -> preview());
        loadPreviewEngine(active);
    }

    private void bindVoiceSystem() {
        boolean openAi = prefs.openAiSelected();
        final String[] values = openAi
                ? new String[]{SpeechRoute.OPENAI, SpeechRoute.ELEVEN, SpeechRoute.LOCAL}
                : new String[]{SpeechRoute.ELEVEN, SpeechRoute.LOCAL};
        final String[] labels = openAi
                ? new String[]{"OpenAI-Stimme", "ElevenLabs (Gabor – original)", "Handy-Stimme"}
                : new String[]{"ElevenLabs (Gabor – original)", "Handy-Stimme"};
        b.voiceSystemDropdown.setSimpleItems(labels);
        String current = prefs.voiceSystem();
        int selected = values.length - 1;
        for (int i = 0; i < values.length; i++) if (values[i].equals(current)) selected = i;
        b.voiceSystemDropdown.setText(labels[selected], false);
        b.voiceSystemDropdown.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= values.length) return;
            prefs.setVoiceSystem(values[position]);
            updateVoiceNote();
            applyVoiceVisibility();
            refreshService();
        });
        setSlider(b.sliderOpenAiTokens, prefs.openAiTokenLimit() / 10000f);
        b.openAiTokenValue.setText(tokenLimitText(prefs.openAiTokenLimit()));
        setSlider(b.sliderElevenChars, prefs.elevenCharLimit() / 1000f);
        b.elevenCharValue.setText(charLimitText(prefs.elevenCharLimit()));
        if (!voiceLimitsBound) {
            voiceLimitsBound = true;
            b.sliderOpenAiTokens.setLabelFormatter(v -> tokenLimitText(Math.round(v) * 10000));
            b.sliderOpenAiTokens.addOnChangeListener((s, value, fromUser) -> {
                int tokens = Math.round(value) * 10000;
                b.openAiTokenValue.setText(tokenLimitText(tokens));
                if (fromUser) prefs.setOpenAiTokenLimit(tokens);
            });
            b.sliderElevenChars.setLabelFormatter(v -> charLimitText(Math.round(v) * 1000));
            b.sliderElevenChars.addOnChangeListener((s, value, fromUser) -> {
                int chars = Math.round(value) * 1000;
                b.elevenCharValue.setText(charLimitText(chars));
                if (fromUser) prefs.setElevenCharLimit(chars);
            });
        }
        updateVoiceNote();
        applyVoiceVisibility();
    }

    /** Werte nach einer Sicherung neu anzeigen, ohne die Regler erneut zu verbinden. */
    private void refreshVoiceControls() {
        boolean openAi = prefs.openAiSelected();
        final String[] values = openAi
                ? new String[]{SpeechRoute.OPENAI, SpeechRoute.ELEVEN, SpeechRoute.LOCAL}
                : new String[]{SpeechRoute.ELEVEN, SpeechRoute.LOCAL};
        final String[] labels = openAi
                ? new String[]{"OpenAI-Stimme", "ElevenLabs (Gabor – original)", "Handy-Stimme"}
                : new String[]{"ElevenLabs (Gabor – original)", "Handy-Stimme"};
        String current = prefs.voiceSystem();
        int selected = values.length - 1;
        for (int i = 0; i < values.length; i++) if (values[i].equals(current)) selected = i;
        b.voiceSystemDropdown.setText(labels[selected], false);
        setSlider(b.sliderOpenAiTokens, prefs.openAiTokenLimit() / 10000f);
        b.openAiTokenValue.setText(tokenLimitText(prefs.openAiTokenLimit()));
        setSlider(b.sliderElevenChars, prefs.elevenCharLimit() / 1000f);
        b.elevenCharValue.setText(charLimitText(prefs.elevenCharLimit()));
        setSlider(b.sliderElevenSpeed, prefs.elevenSpeed());
        setSlider(b.sliderElevenStability, prefs.elevenStability());
        setSlider(b.sliderElevenSimilarity, prefs.elevenSimilarity());
        setSlider(b.sliderElevenStyle, prefs.elevenStyle());
        b.elevenSpeedValue.setText(decimal(prefs.elevenSpeed()));
        b.elevenStabilityValue.setText(decimal(prefs.elevenStability()));
        b.elevenSimilarityValue.setText(decimal(prefs.elevenSimilarity()));
        b.elevenStyleValue.setText(decimal(prefs.elevenStyle()));
        b.switchElevenBoost.setOnCheckedChangeListener(null);
        b.switchElevenBoost.setChecked(prefs.elevenSpeakerBoost());
        b.switchElevenBoost.setOnCheckedChangeListener((v, on) -> prefs.setElevenSpeakerBoost(on));
        updateVoiceNote();
    }

    private void bindElevenSliders() {
        setSlider(b.sliderElevenSpeed, prefs.elevenSpeed());
        setSlider(b.sliderElevenStability, prefs.elevenStability());
        setSlider(b.sliderElevenSimilarity, prefs.elevenSimilarity());
        setSlider(b.sliderElevenStyle, prefs.elevenStyle());
        b.elevenSpeedValue.setText(decimal(prefs.elevenSpeed()));
        b.elevenStabilityValue.setText(decimal(prefs.elevenStability()));
        b.elevenSimilarityValue.setText(decimal(prefs.elevenSimilarity()));
        b.elevenStyleValue.setText(decimal(prefs.elevenStyle()));
        b.switchElevenBoost.setChecked(prefs.elevenSpeakerBoost());
        b.sliderElevenSpeed.addOnChangeListener((s, value, fromUser) -> {
            b.elevenSpeedValue.setText(decimal(value));
            if (fromUser) prefs.setElevenSpeed(value);
        });
        b.sliderElevenStability.addOnChangeListener((s, value, fromUser) -> {
            b.elevenStabilityValue.setText(decimal(value));
            if (fromUser) prefs.setElevenStability(value);
        });
        b.sliderElevenSimilarity.addOnChangeListener((s, value, fromUser) -> {
            b.elevenSimilarityValue.setText(decimal(value));
            if (fromUser) prefs.setElevenSimilarity(value);
        });
        b.sliderElevenStyle.addOnChangeListener((s, value, fromUser) -> {
            b.elevenStyleValue.setText(decimal(value));
            if (fromUser) prefs.setElevenStyle(value);
        });
        b.switchElevenBoost.setOnCheckedChangeListener((v, on) -> prefs.setElevenSpeakerBoost(on));
    }

    private void updateVoiceNote() {
        if (b.voiceRouteNote == null) return;
        SpeechRoute.Engine engine = SpeechRoute.choose(prefs.openAiSelected(), prefs.voiceSystem(), !prefs.elevenKey().isEmpty());
        String route;
        if (!prefs.openAiSelected() && SpeechRoute.OPENAI.equals(prefs.voiceSystem())) {
            route = "OpenAI-Stimme gibt es nur mit dem Anbieter OpenAI. Solange Claude gewählt ist, spricht die Handy-Stimme.";
        } else if (prefs.openAiSelected() && engine != SpeechRoute.Engine.OPENAI) {
            route = "OpenAI liefert nur Text. Gesprochen wird "
                    + (engine == SpeechRoute.Engine.ELEVEN ? "mit ElevenLabs" : "mit der Handy-Stimme")
                    + ". OpenAI-Audio wird nicht erzeugt. Heute: " + prefs.openAiTokensToday(JarvisService.today())
                    + " Tokens, " + prefs.elevenCharsToday(JarvisService.today()) + " ElevenLabs-Zeichen.";
        } else if (engine == SpeechRoute.Engine.ELEVEN) {
            route = "ElevenLabs spricht das Profil " + ElevenVoice.PROFILE_NAME
                    + ". Fällt der Dienst aus, übernimmt die Handy-Stimme. Heute: "
                    + prefs.elevenCharsToday(JarvisService.today()) + " Zeichen.";
        } else if (prefs.openAiSelected()) {
            route = "OpenAI spricht mit der eigenen Stimme. Heute: " + prefs.openAiTokensToday(JarvisService.today()) + " Tokens.";
        } else {
            route = "Claude antwortet, die Handy-Stimme spricht. ElevenLabs und die OpenAI-Stimme wählst du oben.";
        }
        b.voiceRouteNote.setText(route);
    }

    private static String tokenLimitText(int tokens) {
        return tokens <= 0 ? "aus" : tokens + " Tokens";
    }

    private static String charLimitText(int chars) {
        return chars <= 0 ? "aus" : chars + " Zeichen";
    }

    private void preview() {
        saveTextFields();
        SpeechRoute.Engine engine = SpeechRoute.choose(prefs.openAiSelected(), prefs.voiceSystem(), !prefs.elevenKey().isEmpty());
        if (engine == SpeechRoute.Engine.OPENAI) {
            showResult(b.voiceResult, "Probe nur im Gespräch.");
            return;
        }
        if (engine == SpeechRoute.Engine.ELEVEN) {
            showResult(b.voiceResult, "Premium-Stimme wird geladen …");
            elevenPreview.speak(prefs.elevenKey(), prefs.elevenProfile(), PREVIEW_TEXT, new ElevenTts.Listener() {
                @Override public void onStart() { showResult(b.voiceResult, "✓ Premium-Stimme aktiv."); }
                @Override public void onDone() { }
                @Override public void onError(String message) { showResult(b.voiceResult, "✗ " + message); }
            });
            return;
        }
        if (previewTts == null || !previewReady) {
            showResult(b.voiceResult, "Sprachausgabe lädt noch …");
            return;
        }
        b.voiceResult.setVisibility(View.GONE);
        Voices.apply(previewTts, prefs, previewEngine);
        previewTts.speak(Text.sirForDeviceVoice(PREVIEW_TEXT), TextToSpeech.QUEUE_FLUSH, null, "preview");
    }

    /** Nur auf Knopfdruck. Der Schlüssel geht nicht in die Meldung. */
    private void probeKey(String url, String header, String value, android.widget.TextView result) {
        String secret = value == null ? "" : value.trim();
        if (header.equals("Authorization")) secret = secret.startsWith("Bearer ") ? secret.substring(7).trim() : secret;
        if (secret.isEmpty()) {
            showResult(result, "Bitte zuerst einen Schlüssel einfügen.");
            return;
        }
        final String sent = header.equals("Authorization") ? "Bearer " + secret : secret;
        showResult(result, "Prüfe Schlüssel …");
        new Thread(() -> {
            KeyProbe.Outcome outcome;
            try {
                outcome = KeyProbe.get(url, header, sent);
            } catch (java.io.IOException e) {
                outcome = new KeyProbe.Outcome(false, "Netz nicht erreichbar.");
            }
            KeyProbe.Outcome done = outcome;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                showResult(result, (done.ok ? "✓ " : "✗ ") + done.message);
            });
        }, "key-probe").start();
    }

    /** Startet die Probe-Sprachausgabe mit der Engine und füllt die Stimmenliste. */
    private void loadPreviewEngine(String engine) {
        if (previewTts != null) previewTts.shutdown();
        previewReady = false;
        previewEngine = engine;
        b.voiceDropdown.setSimpleItems(new String[]{"Stimmen werden geladen …"});
        b.voiceDropdown.setText("Stimmen werden geladen …", false);
        final TextToSpeech[] holder = new TextToSpeech[1];
        holder[0] = Voices.create(this, engine, status -> {
            if (holder[0] != previewTts || isFinishing()) return;
            if (status != TextToSpeech.SUCCESS) {
                b.voiceDropdown.setText("Diese Sprachausgabe startet nicht – bitte eine andere wählen.", false);
                return;
            }
            previewReady = true;
            voices = Voices.list(previewTts);
            Voice chosen = Voices.choose(previewTts, prefs, engine);
            String[] labels = new String[Math.max(1, voices.size())];
            int selected = 0;
            for (int i = 0; i < voices.size(); i++) {
                labels[i] = Voices.label(voices.get(i));
                if (chosen != null && voices.get(i).getName().equals(chosen.getName())) selected = i;
            }
            if (voices.isEmpty()) labels[0] = "Standardstimme der Engine";
            b.voiceDropdown.setSimpleItems(labels);
            b.voiceDropdown.setText(labels[selected], false);
            b.voiceDropdown.setOnItemClickListener((parent, view, position, id) -> {
                if (position < voices.size()) prefs.setVoiceName(voices.get(position).getName());
            });
        });
        previewTts = holder[0];
    }

    // ---------------------------------------------------------------- Anzeige

    private void setupDisplay() {
        b.switchFloatingJ.setChecked(prefs.floatingJ());
        b.switchFloatingJ.setOnCheckedChangeListener((v, on) -> {
            prefs.setFloatingJ(on);
            if (on && !Settings.canDrawOverlays(this)) requestOverlay();
            updateOverlayWarning();
            refreshService();
        });
        b.switchSubtitles.setChecked(prefs.subtitles());
        b.switchSubtitles.setOnCheckedChangeListener((v, on) -> {
            prefs.setSubtitles(on);
            updateOverlayWarning();
            refreshService();
        });
        b.switchSubtitlesGame.setChecked(prefs.subtitlesInGame());
        b.switchSubtitlesGame.setOnCheckedChangeListener((v, on) -> {
            prefs.setSubtitlesInGame(on);
            updateOverlayWarning();
            refreshService();
        });
        b.positionGroup.check(prefs.subtitlesTop() ? R.id.positionTop : R.id.positionBottom);
        b.positionGroup.addOnButtonCheckedListener((group, id, checked) -> {
            if (checked) prefs.setSubtitlesTop(id == R.id.positionTop);
        });
        b.grantOverlay.setOnClickListener(v -> requestOverlay());
        updateOverlayWarning();
    }

    private void requestOverlay() {
        overlayLauncher.launch(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())));
    }

    private void updateOverlayWarning() {
        boolean floating = b.switchFloatingJ.getVisibility() == View.VISIBLE && prefs.floatingJ();
        boolean needed = floating || prefs.subtitles() || prefs.subtitlesInGame();
        b.overlayWarning.setVisibility(needed && !Settings.canDrawOverlays(this) ? View.VISIBLE : View.GONE);
    }

    // ---------------------------------------------------------------- Spielmodus

    private void setupGame() {
        updateMetaInfo();
        b.metaUpdate.setOnClickListener(v -> updateMetaNow());
        b.switchGame.setChecked(prefs.tftMode());
        b.gameModeHint.setText("TFT-Regeln und Begriffe live per Stimme nachschlagen. Im Spielmodus keine Bildübertragung, Hintergrundsuche oder Zugempfehlung.");
        b.switchProactive.setEnabled(false);
        b.switchGame.setOnCheckedChangeListener((v, on) -> {
            prefs.setTftMode(on);
            refreshService();
        });
        b.switchProactive.setChecked(prefs.proactiveCoach());
        b.switchProactive.setOnCheckedChangeListener((v, on) -> {
            prefs.setProactiveCoach(on);
            refreshService();
        });
        b.switchGameThink.setChecked(prefs.gameThinkDeep());
        b.switchGameThink.setOnCheckedChangeListener((v, on) -> {
            prefs.setGameThinkDeep(on);
            refreshService();
        });
        b.switchGameAuto.setChecked(prefs.gameAuto());
        b.switchGameAuto.setOnCheckedChangeListener((v, on) -> {
            prefs.setGameAuto(on);
            if (on && !GameWatch.permitted(this)) openUsageAccess();
            updateUsageAccess();
            refreshService();
        });
        b.grantUsageAccess.setOnClickListener(v -> openUsageAccess());
        updateUsageAccess();
        b.batteryExempt.setOnClickListener(v -> requestBatteryExemption());
        updateBattery();
    }

    /** Hinweis „Im Hintergrund weiterlaufen lassen“ nur, solange Jarvis der Akku-Optimierung unterliegt. */
    private void updateBattery() {
        android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
        boolean exempt = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        b.batteryBox.setVisibility(exempt ? View.GONE : View.VISIBLE);
    }

    /** Systemdialog „Akku-Optimierung ignorieren?“ direkt für Jarvis – sonst die Liste aller Apps. */
    private void requestBatteryExemption() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception direct) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) {
                // sehr ungewöhnlich – der Hinweis bleibt sichtbar
            }
        }
    }

    /** Knopf „Nutzungsdatenzugriff erlauben“ nur, solange die Erkennung an ist und die Freigabe fehlt. */
    private void updateUsageAccess() {
        b.grantUsageAccess.setVisibility(prefs.gameAuto() && !GameWatch.permitted(this) ? View.VISIBLE : View.GONE);
    }

    /** Systemseite „Nutzungsdatenzugriff“ – möglichst direkt bei Jarvis, sonst die Liste aller Apps. */
    private void openUsageAccess() {
        try {
            startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + getPackageName())));
        } catch (Exception direct) {
            try {
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            } catch (Exception ignored) {
                // sehr ungewöhnlich – der Knopf bleibt sichtbar
            }
        }
    }

    // ---------------------------------------------------------------- Wünsche an die Entwicklung

    /**
     * GitHub-Formular für einen fein eingeschränkten Schlüssel, vorausgefüllt per URL (laut GitHub-Doku:
     * name, description, target_name, expires_in und Berechtigungen). Die Auswahl des Repos lässt
     * GitHub nicht vorausfüllen – das tippt Art selbst an.
     */
    private static final String GITHUB_TOKEN_TEMPLATE = "https://github.com/settings/personal-access-tokens/new"
            + "?name=Jarvis+W%C3%BCnsche"
            + "&description=Jarvis+legt+W%C3%BCnsche+als+Aufgaben+in+sroroxd%2FJarvis+an"
            + "&target_name=sroroxd&expires_in=365&issues=write";

    /** Stand der Issues auf GitHub (null = noch nicht geladen). */
    private java.util.Map<Integer, String> wishStates;
    private boolean wishStatesLoading;

    /** Wunschliste anzeigen; den echten Stand auf GitHub einmal pro Öffnen der Einstellungen nachladen. */
    private void showWishes() {
        if (prefs.openAiSelected()) return;
        b.wishList.setText(Wishes.display(prefs.wishes(), wishStates));
        if (Wishes.load(prefs.wishes()).isEmpty() || wishStates != null || wishStatesLoading) return;
        wishStatesLoading = true;
        new WishSender().fetchStates(prefs.githubToken(), states -> {
            wishStatesLoading = false;
            if (states == null || isFinishing() || isDestroyed()) return;
            wishStates = states;
            b.wishList.setText(Wishes.display(prefs.wishes(), wishStates));
        });
    }

    private void setupWishes() {
        b.githubTokenField.setText(prefs.githubToken());
        b.githubTokenLayout.setHelperText(prefs.githubTokenPreview());
        showWishes();
        b.wishSend.setOnClickListener(v -> sendOpenWishes());
        b.githubTokenCreate.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_TOKEN_TEMPLATE)));
            } catch (Exception ignored) {
                showResult(b.wishResult, "✗ Kein Browser gefunden.");
            }
        });
    }

    /** Schickt alle noch offenen Wünsche als Aufgaben an GitHub. */
    private void sendOpenWishes() {
        prefs.setGithubToken(text(b.githubTokenField));
        b.githubTokenLayout.setHelperText(prefs.githubTokenPreview());
        String token = prefs.githubToken();
        if (token.isEmpty()) {
            showResult(b.wishResult, "✗ Erst den GitHub-Schlüssel eintragen.");
            return;
        }
        java.util.List<Wishes.Wish> open = new java.util.ArrayList<>();
        for (Wishes.Wish w : Wishes.load(prefs.wishes())) if (w.open()) open.add(w);
        if (open.isEmpty()) {
            showResult(b.wishResult, "Keine offenen Wünsche.");
            return;
        }
        showResult(b.wishResult, "Sende " + open.size() + " …");
        WishSender sender = new WishSender();
        int[] left = {open.size()};
        String[] lastError = {null};
        for (Wishes.Wish w : open) {
            sender.send(token, w.title, w.body, JarvisService.today(), (issue, error) -> {
                if (issue > 0) prefs.setWishes(Wishes.markSent(prefs.wishes(), w.title, issue));
                else lastError[0] = error;
                if (--left[0] == 0) {
                    Backup.autoSave(this, prefs);
                    wishStates = null; // neue Aufgaben: Stand neu laden
                    showWishes();
                    showResult(b.wishResult, lastError[0] == null ? "✓ Alle gesendet." : "✗ " + lastError[0]);
                }
            });
        }
    }

    // ---------------------------------------------------------------- Agent-Rückgrat

    private void setupAgent() {
        b.agentTokenField.setText(prefs.agentToken());
        b.switchAgent.setChecked(prefs.agentEnabled());
        b.switchAgent.setOnCheckedChangeListener((v, on) -> {
            prefs.setAgentEnabled(on);
            updateAgentInfo();
            refreshService();
        });
        b.agentTest.setOnClickListener(v -> testAgent());
        updateAgentInfo();
    }

    private void updateAgentInfo() {
        if (!prefs.agentEnabled()) {
            b.agentInfo.setText("Aus – Aufträge gehen an die Claude-API wie bisher.");
        } else if (prefs.agentToken().isEmpty()) {
            b.agentInfo.setText("An, aber ohne Token. Trag das Token ein, sonst weist der Agent jeden Auftrag ab.");
        } else {
            b.agentInfo.setText("An, Port " + prefs.agentPort() + ", Token " + prefs.agentTokenPreview() + ".");
        }
    }

    /** Prüft Erreichbarkeit, Token und Claude-Code-Anmeldung ohne Modellanfrage. */
    private void testAgent() {
        prefs.setAgentToken(text(b.agentTokenField));
        updateAgentInfo();
        showResult(b.agentInfo, "Prüfe …");
        new AgentClient().pruefen(prefs.agentPort(), prefs.agentToken(),
                reply -> showResult(b.agentInfo, reply.ok() ? "✓ " + reply.antwort : "✗ " + reply.fehler));
    }

    // ---------------------------------------------------------------- Gedächtnis und Sicherung

    private void setupBackup() {
        showMemory();
        updateBackupInfo();
        b.backupCreate.setOnClickListener(v -> {
            saveTextFields();
            backupCreate.launch(Backup.FILE_NAME);
        });
        b.backupOpen.setOnClickListener(v -> backupOpen.launch(new String[]{"*/*"}));
    }

    private void onBackupCreated(Uri uri) {
        if (uri == null) return;
        useAsBackupTarget(uri);
        boolean ok = Backup.write(this, prefs, uri);
        b.backupInfo.setText(ok ? "✓ Sicherung eingerichtet. Sie aktualisiert sich ab jetzt automatisch."
                : "✗ Die Sicherungsdatei ließ sich nicht schreiben.");
    }

    private void onBackupOpened(Uri uri) {
        if (uri == null) return;
        try {
            int count = Backup.apply(prefs, Backup.read(this, uri));
            // Die Test-App liest eine Sicherung nur – sie schreibt nie zurück, damit die Sicherung
            // der normalen Jarvis-App unverändert bleibt.
            if (!BuildConfig.TEST_APP) useAsBackupTarget(uri); // künftig in dieselbe Datei sichern
            refreshFromPrefs();
            b.backupInfo.setText("✓ Wiederhergestellt: " + count + " Gedächtniseinträge und deine Einstellungen."
                    + (BuildConfig.TEST_APP ? " Die Test-App ändert diese Datei nicht." : ""));
            refreshService();
        } catch (Exception e) {
            b.backupInfo.setText("✗ Das ist keine gültige Jarvis-Sicherung.");
        }
    }

    /** Merkt sich die Datei dauerhaft als Sicherungsziel (Zugriff bleibt auch nach Neustarts erhalten). */
    private void useAsBackupTarget(Uri uri) {
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            prefs.setBackupUri(uri.toString());
        } catch (Exception e) {
            prefs.setBackupUri("");
        }
    }

    private void updateBackupInfo() {
        b.backupInfo.setText(prefs.backupUri().isEmpty()
                ? "Noch keine Sicherung eingerichtet."
                : "✓ Automatische Sicherung aktiv.");
    }

    /** Zeigt nach einer Wiederherstellung die übernommenen Werte an. */
    private void refreshFromPrefs() {
        updateAgentInfo();
        showWishes();
        showMemory();
        // Auch die Schlüssel neu anzeigen: Sonst schrieb das Verlassen der Einstellungen (saveTextFields) die
        // alten, meist leeren Felder zurück – und die eben wiederhergestellten Schlüssel waren wieder weg.
        b.keyField.setText(prefs.apiKey());
        b.keyLayout.setHelperText(prefs.apiKeyPreview());
        b.elevenKeyField.setText(prefs.elevenKey());
        b.agentTokenField.setText(prefs.agentToken());
        b.githubTokenField.setText(prefs.githubToken());
        b.githubTokenLayout.setHelperText(prefs.githubTokenPreview());
        if (openAiKeyField != null) openAiKeyField.setText(prefs.openAiKey());
        b.modelField.setText(prefs.rawModel());
        b.elevenVoiceField.setText(prefs.rawElevenVoice());
        b.elevenModelField.setText(prefs.rawElevenModel());
        refreshVoiceControls();
        b.switchListen.setChecked(prefs.alwaysListen());
        setSlider(b.sliderSensitivity, prefs.sensitivity());
        b.switchEarcon.setChecked(prefs.earcon());
        b.switchBargeIn.setChecked(prefs.bargeIn());
        setSlider(b.sliderBargeIn, prefs.bargeInSensitivity());
        b.switchEchoCall.setChecked(prefs.echoCallMode());
        b.switchGameAuto.setChecked(prefs.gameAuto());
        b.switchGameThink.setChecked(prefs.gameThinkDeep());
        b.switchProactive.setChecked(prefs.proactiveCoach());
        setSlider(b.sliderPause, prefs.pauseMs() / 1000f);
        setSlider(b.sliderCostLimit, prefs.costLimitCents() / 100f);
        setSlider(b.sliderRate, prefs.rate());
        setSlider(b.sliderPitch, prefs.pitch());
        b.switchFloatingJ.setChecked(prefs.floatingJ());
        b.switchSubtitles.setChecked(prefs.subtitles());
        b.switchSubtitlesGame.setChecked(prefs.subtitlesInGame());
        b.positionGroup.check(prefs.subtitlesTop() ? R.id.positionTop : R.id.positionBottom);
        b.switchGame.setChecked(prefs.tftMode());
        String active = Voices.resolveEngine(this, prefs);
        for (int i = 0; i < engines.size(); i++) {
            if (engines.get(i).pkg.equals(active)) b.engineDropdown.setText(engines.get(i).label, false);
        }
        loadPreviewEngine(active);
        if (openAiProviderSwitch != null) openAiProviderSwitch.setChecked(prefs.openAiSelected());
        applyProviderUi();
    }

    // ---------------------------------------------------------------- Speichern

    @Override
    protected void onResume() {
        super.onResume();
        // Jarvis kann sich im Hintergrund Neues gemerkt haben.
        showMemory();
        updateOverlayWarning();
        updateUsageAccess(); // zurück von der Systemseite: Freigabe erteilt?
        updateBattery();
        applyProviderUi();
        refreshService();
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveTextFields();
        refreshService();
    }

    @Override
    protected void onDestroy() {
        if (previewTts != null) previewTts.shutdown();
        if (elevenPreview != null) elevenPreview.stop();
        super.onDestroy();
    }

    private void saveTextFields() {
        prefs.setApiKey(text(b.keyField));
        b.keyLayout.setHelperText(prefs.apiKeyPreview());
        String model = text(b.modelField).trim();
        if (!model.isEmpty() && !Prefs.isValidModel(model)) {
            b.modelField.setText("");
            model = "";
            b.modelLayout.setError("Kein gültiger Modellname – Jarvis wählt automatisch.");
        } else {
            b.modelLayout.setError(null);
        }
        prefs.setModel(model);
        String memory = text(b.memoryField);
        if (!memory.equals(shownMemory)) {
            prefs.setMemory(memory);
            shownMemory = prefs.memory();
        }
        prefs.setAgentToken(text(b.agentTokenField));
        prefs.setGithubToken(text(b.githubTokenField));
        b.githubTokenLayout.setHelperText(prefs.githubTokenPreview());
        prefs.setElevenKey(text(b.elevenKeyField));
        prefs.setElevenVoice(text(b.elevenVoiceField));
        prefs.setElevenModel(text(b.elevenModelField));
        updateVoiceNote();
        if (openAiKeyField != null) prefs.setOpenAiKey(openAiKeyField.getText().toString());
        showCredentialsError();
        Backup.autoSave(this, prefs);
    }

    private void showCredentialsError() {
        if (!prefs.credentialsError().isEmpty()) showResult(b.keyResult, prefs.credentialsError());
    }

    private void showMemory() {
        shownMemory = prefs.memory();
        b.memoryField.setText(shownMemory);
    }

    /** Läuft Jarvis, übernimmt er die Änderungen sofort. */
    private void refreshService() {
        Backup.autoSave(this, prefs);
        if (JarvisService.isRunning()) {
            startService(new Intent(this, JarvisService.class).setAction(JarvisService.ACTION_REFRESH));
        }
    }

    // ---------------------------------------------------------------- Hilfen

    private static String text(android.widget.EditText e) {
        return e.getText() == null ? "" : e.getText().toString();
    }

    private void updateMetaInfo() {
        String date = prefs.metaDate();
        if (date.isEmpty()) {
            b.metaInfo.setText("Noch keine Meta recherchiert.");
            return;
        }
        String text = Meta.clean(prefs.metaText()).replaceAll("\\s+", " ").trim();
        if (text.length() > 160) text = text.substring(0, 160) + " …";
        b.metaInfo.setText("Stand " + date + ": " + text);
    }

    /** Recherche sofort starten (z. B. nach einem neuen Patch). */
    private void updateMetaNow() {
        if (prefs.openAiSelected()) {
            b.metaInfo.setText("Der OpenAI-Test startet keine Claude-Meta-Recherche.");
            return;
        }
        saveTextFields();
        if (prefs.apiKey().isEmpty()) {
            b.metaInfo.setText("Die Meta-Recherche braucht einen Claude-Schlüssel (sk-ant-…).");
            return;
        }
        b.metaUpdate.setEnabled(false);
        b.metaInfo.setText("Recherchiere die aktuelle Meta … (dauert etwa 20–40 Sekunden)");
        final String today = JarvisService.today();
        new ClaudeClient().sendWithWebSearch(prefs.apiKey(), Meta.MODEL, Meta.system(), Meta.prompt(today),
                Meta.MAX_SEARCHES, new ClaudeClient.Callback() {
                    @Override
                    public void onResult(String text) {
                        if (!Meta.isPlausible(text)) {
                            b.metaUpdate.setEnabled(true);
                            b.metaInfo.setText("✗ Recherche unvollständig – kein Set oder Patch erkennbar. Bitte später noch einmal.");
                            return;
                        }
                        prefs.setMeta(text, today);
                        b.metaUpdate.setEnabled(true);
                        updateMetaInfo();
                    }

                    @Override
                    public void onError(String message) {
                        b.metaUpdate.setEnabled(true);
                        b.metaInfo.setText("✗ " + message);
                    }
                });
    }

    private void showResult(android.widget.TextView view, String message) {
        view.setText(message);
        view.setVisibility(View.VISIBLE);
    }

    /** Setzt einen Schieberegler sicher (auf Raster und Bereich), sonst wirft Material eine Ausnahme. */
    private static void setSlider(Slider s, float value) {
        float from = s.getValueFrom();
        float to = s.getValueTo();
        float step = s.getStepSize();
        float v = Math.max(from, Math.min(to, value));
        if (step > 0) {
            v = from + Math.round((v - from) / step) * step;
            v = Math.round(v * 1000f) / 1000f;
            v = Math.max(from, Math.min(to, v));
        }
        s.setValue(v);
    }

    private static Slider.OnSliderTouchListener onRelease(Runnable r) {
        return new Slider.OnSliderTouchListener() {
            @Override public void onStartTrackingTouch(Slider slider) { }
            @Override public void onStopTrackingTouch(Slider slider) { r.run(); }
        };
    }

    private String seconds(float v) {
        return String.format(Locale.GERMANY, "%.1f s", v);
    }

    private String decimal(float v) {
        return String.format(Locale.GERMANY, "%.2f", v);
    }

    private String pitchText(float v) {
        return decimal(v) + (v < 0.995f ? " (tiefer)" : v > 1.005f ? " (höher)" : "");
    }

    private void organizePages() {
        LinearLayout talk = bodyOf(b.speechControlCard);
        LinearLayout voice = bodyOf(b.voiceCard);
        LinearLayout game = bodyOf(b.cardGame);
        moveRange(talk, "Tagesgrenze für Kosten", "0 = keine Grenze", b.costClaude);
        moveRange(voice, "OpenAI-Token pro Tag", "ohne ElevenLabs", b.costAdvanced);
        LinearLayout fine = new LinearLayout(this);
        fine.setOrientation(LinearLayout.VERTICAL);
        fine.setVisibility(View.GONE);
        moveRange(talk, "Unterbrechen mit", "nur dieses Wort erkennt", fine);
        moveRange(talk, "Empfindlichkeit beim Dazwischenreden", "wieder niedriger stellen", fine);
        moveRange(talk, "Sprechpause bis zum Absenden", "bevor er antwortet", fine);
        if (fine.getChildCount() > 0) insertFold(talk, fine);
        LinearLayout voiceFine = new LinearLayout(this);
        voiceFine.setOrientation(LinearLayout.VERTICAL);
        voiceFine.setVisibility(View.GONE);
        int tempo = find(voice, "Tempo");
        int pitch = find(voice, "Tonhöhe");
        if (tempo >= 0 && pitch >= tempo) {
            int end = pitch;
            if (pitch + 1 < voice.getChildCount() && voice.getChildAt(pitch + 1) instanceof Slider) end = pitch + 1;
            java.util.List<View> views = new java.util.ArrayList<>();
            for (int i = tempo; i <= end; i++) views.add(voice.getChildAt(i));
            for (View view : views) voice.removeView(view);
            for (View view : views) voiceFine.addView(view);
        }
        moveRange(voice, "ElevenLabs-Tempo", "Speaker-Boost", voiceFine);
        if (voiceFine.getChildCount() > 0) insertFold(voice, voiceFine);
        LinearLayout gameFine = new LinearLayout(this);
        gameFine.setOrientation(LinearLayout.VERTICAL);
        gameFine.setVisibility(View.GONE);
        moveRange(game, "Gründlicher nachdenken", "spürbar langsamer", gameFine);
        moveRange(game, "Samsung beendet", "eigenes Risiko", gameFine);
        if (gameFine.getChildCount() > 0) insertFold(game, gameFine);
        b.costAdvancedToggle.setOnClickListener(v -> toggleBox(b.costAdvanced, b.costAdvancedToggle));
    }

    private void insertFold(LinearLayout body, LinearLayout box) {
        android.widget.Button toggle = new android.widget.Button(this);
        toggle.setText("Erweitert");
        toggle.setOnClickListener(v -> toggleBox(box, toggle));
        body.addView(toggle);
        body.addView(box);
    }

    private void toggleBox(View box, android.widget.Button toggle) {
        boolean show = box.getVisibility() != View.VISIBLE;
        box.setVisibility(show ? View.VISIBLE : View.GONE);
        toggle.setText(show ? "Erweitert ausblenden" : "Erweitert");
    }

    private LinearLayout bodyOf(View card) {
        return (LinearLayout) ((android.view.ViewGroup) card).getChildAt(0);
    }

    private void moveRange(LinearLayout body, String start, String end, LinearLayout dest) {
        int a = find(body, start);
        int c = find(body, end);
        if (a < 0 || c < a) return;
        java.util.List<View> views = new java.util.ArrayList<>();
        for (int i = a; i <= c; i++) views.add(body.getChildAt(i));
        for (View view : views) body.removeView(view);
        for (View view : views) dest.addView(view);
    }

    private int find(LinearLayout body, String snippet) {
        for (int i = 0; i < body.getChildCount(); i++) {
            if (textOf(body.getChildAt(i)).contains(snippet)) return i;
        }
        return -1;
    }

    private String textOf(View view) {
        if (view instanceof android.widget.TextView) return ((android.widget.TextView) view).getText().toString();
        if (view instanceof android.view.ViewGroup) {
            StringBuilder all = new StringBuilder();
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) all.append(textOf(group.getChildAt(i)));
            return all.toString();
        }
        return "";
    }

    private android.widget.EditText coachNoteField(String hint, String value) {
        android.widget.EditText field = new android.widget.EditText(this);
        field.setHint(hint);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(CoachMemory.LIMIT)});
        field.setText(value);
        field.setMinLines(2);
        field.setMaxLines(5);
        return field;
    }

    private void editCoachMemory() {
        String oldRules = prefs.coachRules();
        String oldMatch = prefs.activeCoachMatch();
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        form.setPadding(padding, 0, padding, 0);
        android.widget.TextView info = new android.widget.TextView(this);
        info.setText("Stilwünsche bleiben auf dem Handy und werden bei TFT-Fragen mitgeschickt. "
                + "Eine Match-Notiz bleibt in dieser Testversion nur lokal; sie wird nicht mitgeschickt "
                + "und verfällt nach 75 Minuten. Keine Geheimnisse eintragen.");
        form.addView(info);
        android.widget.EditText rules = coachNoteField("Zusätzliche Coaching-Regeln", oldRules);
        android.widget.EditText match = coachNoteField("Bestätigte Match-Notiz", oldMatch);
        form.addView(rules);
        form.addView(match);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(form);
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("TFT-Gedächtnis")
                .setView(scroll)
                .setPositiveButton("Speichern", (d, w) -> {
                    String updatedRules = CoachMemory.normalize(text(rules));
                    String updatedMatch = CoachMemory.normalize(text(match));
                    if (!updatedRules.equals(oldRules)) prefs.setCoachRules(updatedRules);
                    if (!updatedMatch.equals(oldMatch)) prefs.setCoachMatch(updatedMatch);
                })
                .setNeutralButton("Match-Notiz löschen", (d, w) -> prefs.setCoachMatch(""))
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void wireHub() {
        b.editCoachMemory.setOnClickListener(v -> editCoachMemory());
        b.rowProvider.setOnClickListener(v -> showPage("KI-Anbieter", b.cardProvider));
        b.rowVoice.setOnClickListener(v -> showPage("Stimme", b.voiceCard));
        b.rowTalk.setOnClickListener(v -> showPage("Gespräch", b.speechControlCard));
        b.rowScreen.setOnClickListener(v -> showPage("Bildschirm & TFT", b.cardDisplay, b.cardGame));
        b.rowCosts.setOnClickListener(v -> showPage("Kosten & Limits", b.costCard));
        b.rowKeys.setOnClickListener(v -> showPage("API-Schlüssel", b.cardBrain));
        b.switchAutoUpdate.setChecked(prefs.autoInstallUpdates());
        b.switchAutoUpdate.setEnabled(!BuildConfig.DEBUG && (!BuildConfig.TEST_APP || !BuildConfig.BRANCH.isEmpty()));
        b.switchAutoUpdate.setOnCheckedChangeListener((v, checked) -> prefs.setAutoInstallUpdates(checked));
        b.rowUpdates.setOnClickListener(v -> showPage("Updates", b.switchAutoUpdate, b.checkUpdate));
        b.rowBackup.setOnClickListener(v -> showPage("Sicherung", b.cardBackup, b.memoryCard, b.wishesCard, b.agentCard));
        b.rowHelp.setOnClickListener(v -> showPage("Hilfe & Info", b.cardHelp, b.versionText));
        b.resetRecommended.setOnClickListener(v -> confirmReset());
    }

    private void confirmReset() {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Empfohlene Werte")
                .setMessage("Stellt die empfohlenen Schalter wieder her. API-Schlüssel bleiben auf dem Handy.")
                .setPositiveButton("Zurücksetzen", (d, w) -> {
                    prefs.applyRecommended();
                    recreate();
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void showHub() {
        b.settingsHub.setVisibility(View.VISIBLE);
        b.settingsDetail.setVisibility(View.GONE);
        b.toolbar.setTitle("Einstellungen");
        refreshHub();
        b.settingsScroll.scrollTo(0, 0);
    }

    private void showPage(String title, View... shown) {
        b.settingsHub.setVisibility(View.GONE);
        b.settingsDetail.setVisibility(View.VISIBLE);
        for (View view : new View[]{b.cardProvider, b.cardBrain, b.speechControlCard, b.voiceCard, b.cardDisplay,
                b.cardGame, b.costCard, b.wishesCard, b.agentCard, b.memoryCard, b.cardBackup, b.cardHelp,
                b.switchAutoUpdate, b.checkUpdate, b.versionText}) {
            view.setVisibility(View.GONE);
        }
        for (View view : shown) view.setVisibility(View.VISIBLE);
        if (java.util.Arrays.asList(shown).contains(b.speechControlCard) && !prefs.openAiSelected()) {
            b.speechControlCard.setVisibility(View.VISIBLE);
        }
        applyProviderUi();
        b.toolbar.setTitle(title);
        b.settingsScroll.scrollTo(0, 0);
    }

    private void applyVoiceVisibility() {
        SpeechRoute.Engine engine = SpeechRoute.choose(prefs.openAiSelected(), prefs.voiceSystem(), !prefs.elevenKey().isEmpty());
        boolean local = engine == SpeechRoute.Engine.LOCAL;
        boolean openAiVoice = engine == SpeechRoute.Engine.OPENAI;
        b.engineLayout.setVisibility(local ? View.VISIBLE : View.GONE);
        b.voiceLayout.setVisibility(local ? View.VISIBLE : View.GONE);
        b.previewVoice.setVisibility(openAiVoice ? View.GONE : View.VISIBLE);
        b.voicePreviewNote.setVisibility(openAiVoice ? View.VISIBLE : View.GONE);
        b.elevenKeyLayout.setVisibility(engine == SpeechRoute.Engine.OPENAI ? View.GONE : View.VISIBLE);
        b.testElevenKey.setVisibility(engine == SpeechRoute.Engine.ELEVEN || !prefs.elevenKey().isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void refreshHub() {
        boolean openAi = prefs.openAiSelected();
        b.hubProvider.setText(openAi ? "KI-Anbieter · OpenAI Realtime" : "KI-Anbieter · Claude");
        String voice;
        String system = prefs.voiceSystem();
        if (!openAi && SpeechRoute.OPENAI.equals(system)) system = SpeechRoute.LOCAL;
        if (SpeechRoute.ELEVEN.equals(system)) voice = "Stimme · ElevenLabs Gabor";
        else if (SpeechRoute.OPENAI.equals(system) && openAi) voice = "Stimme · OpenAI";
        else voice = "Stimme · Handy";
        b.hubVoice.setText(voice);
        b.hubUpdate.setText("Build " + BuildConfig.VERSION_CODE + " · Nach Updates suchen");
        b.hubRowProvider.setText(openAi ? "OpenAI Realtime" : "Claude");
        b.hubRowVoice.setText(voice.substring(voice.indexOf('·') + 2));
        b.hubRowTalk.setText(prefs.alwaysListen() ? "Immer zuhören" : "Auf Antippen");
        b.hubRowScreen.setText(prefs.tftMode() ? "Spielmodus an" : "Spielmodus aus");
        b.hubRowCosts.setText(openAi ? "OpenAI-Token und ElevenLabs-Zeichen" : "Claude-Tagesgrenze");
        boolean key = openAi ? !prefs.openAiKey().isEmpty() : !prefs.apiKey().isEmpty();
        b.hubRowKeys.setText(key ? "Schlüssel eingetragen" : "Schlüssel fehlt");
        b.hubRowUpdates.setText("Nach Updates suchen");
        b.hubRowBackup.setText("Gedächtnis und Einstellungen");
        b.hubRowHelp.setText("Blitzchen " + versionName());
    }

    private String versionName() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName;
        } catch (Exception e) {
            return "";
        }
    }
}
