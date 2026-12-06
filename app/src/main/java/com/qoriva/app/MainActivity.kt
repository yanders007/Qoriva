package com.qoriva.app

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.*
import android.graphics.Typeface
import android.text.InputType
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var conversation: LinearLayout
    private lateinit var promptInput: EditText
    private lateinit var modeButton: Button
    private lateinit var modelButton: Button
    private lateinit var statusText: TextView
    private lateinit var keyStore: SecureKeyStore
    private lateinit var store: LocalStore
    private val prefs by lazy { getSharedPreferences("qoriva_settings", MODE_PRIVATE) }
    private val executor = Executors.newFixedThreadPool(5)
    private var mode = "Simple"
    private var agentCount = 3
    private var selectedModel: AiModel? = null
    private var models: List<AiModel> = emptyList()
    private var chatId = -1L
    private var pendingVerifier: String? = null
    private var pendingState: String? = null
    private var allowPaid = false
    private var memoryEnabled = false
    private var showIndividual = false
    private var currentSkill = "Aucun skill"
    private val responseTimes = mutableMapOf<String, Long>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        keyStore = SecureKeyStore(this)
        store = LocalStore(this)
        allowPaid = prefs.getBoolean("allow_paid", false)
        memoryEnabled = prefs.getBoolean("memory_enabled", false)
        mode = prefs.getString("mode", "Simple") ?: "Simple"
        agentCount = prefs.getInt("agent_count", 3)
        chatId = store.createChat("Nouvelle conversation")
        buildInterface()
        refreshConnection()
        handleOAuthCallback(intent)
        if (keyStore.readApiKey() != null) loadModels()
        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 2302)
        }
    }

    private fun buildInterface() {
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setBackgroundColor(0xFF080808.toInt())
        }
        scroll.addView(root)
        setContentView(scroll)

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
        val menu = button("☰") { showMainMenu() }
        val brand = text("✦  QORIVA", 25f, true).apply { gravity = Gravity.CENTER }
        val fresh = button("＋") { newChat() }
        header.addView(menu, weight(0.18f)); header.addView(brand, weight(0.64f)); header.addView(fresh, weight(0.18f))
        root.addView(header)
        root.addView(space(14))
        statusText = text("Connexion OpenRouter requise", 12f, false, 0xFFAAAAAA.toInt())
        root.addView(statusText)
        val connection = button("Connecter OpenRouter") { if (keyStore.readApiKey() == null) startOpenRouterLogin() else disconnect() }
        connection.tag = "connection"
        root.addView(connection, match())
        root.addView(space(10))
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        modeButton = button(mode) { showModeMenu() }
        modelButton = button("Choisir un modèle") { showModelPicker() }
        controls.addView(modeButton, weight(0.42f)); controls.addView(modelButton, weight(0.58f))
        root.addView(controls)
        root.addView(space(12))
        val welcome = text("Que souhaitez-vous faire ?", 24f, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(34), 0, dp(10)) }
        root.addView(welcome)
        root.addView(text("Plusieurs intelligences. Une seule expérience.", 15f, false, 0xFFB8B8B8.toInt()).apply { gravity = Gravity.CENTER })
        root.addView(space(20))
        val shortcuts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listOf("Analyser une image", "Programmer ou déboguer", "Recherche et exploration").forEach { label ->
            val b = button("◇   $label") { promptInput.setText("$label : "); promptInput.setSelection(promptInput.text.length) }
            shortcuts.addView(b, match()); shortcuts.addView(space(4))
        }
        root.addView(shortcuts)
        root.addView(space(10))
        conversation = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(conversation, match())
        root.addView(space(10))
        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(8), dp(8)); setBackgroundColor(0xFF252525.toInt())
        }
        val attach = button("+") { showAttachmentInfo() }
        promptInput = EditText(this).apply {
            hint = "Demandez quelque chose à QORIVA…"
            setTextColor(0xFFFFFFFF.toInt()); setHintTextColor(0xFF999999.toInt())
            setBackgroundColor(0x00000000); textSize = 16f; minLines = 1; maxLines = 5
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val send = button("↑") { sendMessage() }
        composer.addView(attach, LinearLayout.LayoutParams(dp(42), dp(48)))
        composer.addView(promptInput, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        composer.addView(send, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(composer)
        root.addView(space(6))
        root.addView(text("QORIVA • Les modèles gratuits sont prioritaires. Les limites dépendent des fournisseurs.", 10f, false, 0xFF777777.toInt()))
    }

    private fun showMainMenu() {
        AlertDialog.Builder(this).setTitle("QORIVA")
            .setItems(arrayOf("Paramètres", "Skills", "Suivi des modèles et quotas", "Nouvelle conversation", "À propos")) { _, which ->
                when (which) { 0 -> showSettings(); 1 -> showSkills(); 2 -> showUsage(); 3 -> newChat(); else -> showAbout() }
            }.show()
    }

    private fun showModeMenu() {
        AlertDialog.Builder(this).setTitle("Mode de fonctionnement")
            .setItems(arrayOf("Simple — un agent choisit", "Multi-Agent — réponses + synthèse", "Expert — orchestration renforcée")) { _, which ->
                mode = listOf("Simple", "Multi-Agent", "Expert")[which]
                prefs.edit().putString("mode", mode).apply()
                modeButton.text = mode
                if (mode == "Multi-Agent" || mode == "Expert") chooseAgentCount()
            }.show()
    }

    private fun chooseAgentCount() {
        val options = arrayOf("1–2 agents", "3–5 agents", "6–8 agents")
        AlertDialog.Builder(this).setTitle("Combien d'agents consulter ?")
            .setSingleChoiceItems(options, when { agentCount <= 2 -> 0; agentCount <= 5 -> 1; else -> 2 }) { dialog, which ->
                agentCount = when (which) { 0 -> 2; 1 -> 3; else -> 6 }
                prefs.edit().putInt("agent_count", agentCount).apply()
                dialog.dismiss()
            }.setNegativeButton("Garder", null).show()
    }

    private fun showModelPicker() {
        if (models.isEmpty()) { loadModels(); toast("Chargement du catalogue…"); return }
        val visible = if (allowPaid) models else models.filter { it.isFree }
        val labels = visible.map { "${it.name} · ${if (it.isFree) "Gratuit" else "Payant"} · ${it.provider}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Modèles disponibles")
            .setItems(labels) { _, index -> selectedModel = visible[index]; modelButton.text = selectedModel?.name ?: "Modèle" }
            .setNegativeButton("Fermer", null).show()
    }

    private fun sendMessage() {
        val prompt = promptInput.text.toString().trim()
        if (prompt.isBlank()) return
        val key = keyStore.readApiKey()
        if (key == null) { toast("Connecte OpenRouter avant d'envoyer un message."); return }
        val chosen = selectedModel
        if (chosen == null) { toast("Choisis un modèle."); showModelPicker(); return }
        if (!allowPaid && !chosen.isFree) { toast("Le filtre gratuit bloque ce modèle."); return }

        promptInput.text.clear()
        addMessage(prompt, true)
        val priorHistory = if (memoryEnabled) store.recentMessages(chatId) else JSONArray()
        if (memoryEnabled) store.addMessage(chatId, "user", prompt)
        val loading = addMessage("QORIVA réfléchit…", false)
        val client = OpenRouterClient(key)
        val skills = store.listSkills()
        val system = buildString {
            append("Tu es QORIVA, un assistant utile, rigoureux et clair. Réponds en français sauf demande contraire.")
            if (currentSkill != "Aucun skill") append("\nSkill actif : $currentSkill.")
            skills.forEach { append("\nConsigne skill ${it.first}: ${it.second}") }
        }
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        for (i in 0 until priorHistory.length()) messages.put(priorHistory.getJSONObject(i))
        messages.put(JSONObject().put("role", "user").put("content", prompt))
        executor.execute {
            try {
                val startedAt = System.currentTimeMillis()
                val answer: Pair<String, List<Pair<String, String>>> =
                    if (mode == "Simple") {
                        client.sendMessage(chosen.id, messages) to emptyList()
                    } else {
                        runMultiAgent(client, prompt, system, chosen)
                    }
                synchronized(responseTimes) { responseTimes[chosen.id] = System.currentTimeMillis() - startedAt }
                runOnUiThread {
                    loading.text = answer.first
                    if (memoryEnabled) store.addMessage(chatId, "assistant", answer.first)
                    if (answer.second.isNotEmpty()) addIndividualAnswers(answer.second)
                    refreshUsageQuietly()
                }
            } catch (e: Exception) {
                runOnUiThread { loading.text = "Erreur : ${e.message ?: "requête impossible"}" }
            }
        }
    }

    private fun runMultiAgent(client: OpenRouterClient, prompt: String, system: String, fallback: AiModel): Pair<String, List<Pair<String, String>>> {
        val pool = models.filter { allowPaid || it.isFree }.filter { it.id != fallback.id }.ifEmpty { listOf(fallback) }
        val count = if (mode == "Expert") minOf(5, maxOf(3, agentCount)) else agentCount
        val selected = (listOf(fallback) + pool).distinctBy { it.id }.take(count)
        val answers = selected.mapIndexed { index, model ->
            val role = when (index) {
                0 -> "Analyse la demande et propose une réponse complète."
                1 -> "Vérifie les faits, les limites et les oublis possibles."
                2 -> "Cherche une approche alternative, pratique et concise."
                3 -> "Évalue la qualité, la logique et les risques."
                else -> "Apporte une expertise complémentaire et des améliorations."
            }
            val msgs = JSONArray()
                .put(JSONObject().put("role", "system").put("content", "$system $role Réponds directement à la demande."))
                .put(JSONObject().put("role", "user").put("content", prompt))
            model to client.sendMessage(model.id, msgs)
        }
        val individual = answers.map { it.first.name to it.second }
        val synthesisPrompt = buildString {
            append("Tu es le synthétiseur de QORIVA. Fusionne les réponses suivantes en une réponse unique, utile, cohérente et en français. ")
            append("Résous les contradictions explicitement, ne répète pas inutilement et n'invente pas de faits.\n\n")
            answers.forEachIndexed { i, pair ->
                append("RÉPONSE ${i + 1} — ${pair.first.name}:\n${pair.second}\n\n")
            }
            append("Demande initiale : $prompt")
        }
        val synthMessages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", "Tu es le rédacteur de synthèse de QORIVA."))
            .put(JSONObject().put("role", "user").put("content", synthesisPrompt))
        val synthesizer = pool.firstOrNull() ?: fallback
        val synthStarted = System.currentTimeMillis()
        val synthesis = client.sendMessage(synthesizer.id, synthMessages)
        synchronized(responseTimes) { responseTimes[synthesizer.id] = System.currentTimeMillis() - synthStarted }
        return synthesis to individual
    }

    private fun addIndividualAnswers(answers: List<Pair<String, String>>) {
        val toggle = Button(this).apply {
            text = if (showIndividual) "Masquer les réponses initiales des agents" else "Voir les réponses initiales des agents (${answers.size})"
            setTextColor(0xFFB8C5FF.toInt()); setBackgroundColor(0xFF202020.toInt())
        }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        toggle.setOnClickListener {
            showIndividual = !showIndividual
            panel.visibility = if (showIndividual) View.VISIBLE else View.GONE
            toggle.text = if (showIndividual) "Masquer les réponses initiales des agents" else "Voir les réponses initiales des agents (${answers.size})"
        }
        conversation.addView(toggle)
        conversation.addView(panel)
        answers.forEachIndexed { i, item ->
            val title = text("${i + 1}. ${item.first}", 14f, true)
            panel.addView(title)
            panel.addView(text(item.second, 14f, false, 0xFFCCCCCC.toInt()))
            panel.addView(space(8))
        }
    }

    private fun showSettings() {
        val paid = Switch(this).apply { text = "Autoriser les modèles payants"; isChecked = allowPaid; setTextColor(0xFFFFFFFF.toInt()) }
        val memory = Switch(this).apply { text = "Activer la mémoire persistante locale"; isChecked = memoryEnabled; setTextColor(0xFFFFFFFF.toInt()) }
        val customKey = EditText(this).apply { hint = "Clé API OpenRouter personnelle (facultatif)"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)); addView(paid); addView(memory); addView(text("La clé personnelle remplace la clé liée au compte sur cet appareil.", 12f, false)); addView(customKey) }
        AlertDialog.Builder(this).setTitle("Paramètres")
            .setView(layout)
            .setPositiveButton("Enregistrer") { _, _ ->
                allowPaid = paid.isChecked
                memoryEnabled = memory.isChecked
                prefs.edit().putBoolean("allow_paid", allowPaid).putBoolean("memory_enabled", memoryEnabled).apply()
                val key = customKey.text.toString().trim()
                if (key.isNotEmpty()) {
                    if (key.startsWith("sk-or-")) { keyStore.saveApiKey(key); refreshConnection(); loadModels() }
                    else toast("Format de clé OpenRouter non reconnu.")
                } else loadModels()
            }.setNeutralButton("Réinitialiser la clé personnelle") { _, _ ->
                toast("Pour réutiliser la clé OAuth, reconnecte ton compte OpenRouter.")
                keyStore.clear(); refreshConnection()
            }.setNegativeButton("Annuler", null).show()
    }

    private fun showSkills() {
        val names = arrayOf("Aucun skill", "Développeur logiciel", "Recherche structurée", "Rédaction et synthèse", "Ajouter un skill")
        AlertDialog.Builder(this).setTitle("Skills")
            .setItems(names) { _, which ->
                if (which == names.lastIndex) addCustomSkill()
                else {
                    currentSkill = names[which]
                    toast("Skill actif : $currentSkill")
                }
            }.show()
    }

    private fun addCustomSkill() {
        val name = EditText(this).apply { hint = "Nom du skill" }
        val instructions = EditText(this).apply { hint = "Instructions du skill"; minLines = 4; gravity = Gravity.TOP }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), 0); addView(name); addView(instructions) }
        AlertDialog.Builder(this).setTitle("Créer un skill").setView(box)
            .setPositiveButton("Ajouter") { _, _ ->
                val n = name.text.toString().trim(); val d = instructions.text.toString().trim()
                if (n.isNotBlank() && d.isNotBlank()) { store.addSkill(n, d); currentSkill = n; toast("Skill ajouté et activé.") }
            }.setNegativeButton("Annuler", null).show()
    }

    private fun showUsage() {
        val key = keyStore.readApiKey() ?: run { toast("Connecte OpenRouter d'abord."); return }
        statusText.text = "Lecture des limites du compte…"
        executor.execute {
            try {
                val response = OpenRouterClient(key).getKeyUsage()
                val data = response.optJSONObject("data") ?: response
                val limit = data.optDouble("limit", Double.NaN)
                val usage = data.optDouble("usage", 0.0)
                val remaining = if (limit.isNaN() || limit <= 0) "Non communiqué" else "${"%.2f".format(limit - usage)} / ${"%.2f".format(limit)}"
                val percent = if (limit.isNaN() || limit <= 0) -1 else ((usage / limit) * 100).roundToInt()
                runOnUiThread {
                    val model = selectedModel
                    val observed = model?.let { synchronized(responseTimes) { responseTimes[it.id] } }
                    val details = if (model == null) "Aucun modèle sélectionné." else buildString {
                        append("\n\nMODÈLE SÉLECTIONNÉ\nNom : ${model.name}\nFournisseur : ${model.provider}")
                        append("\nCapacités : ${if (model.inputModalities.isEmpty()) "texte (déclaré/inconnu)" else model.inputModalities.joinToString(", ")}")
                        append("\nFenêtre de contexte : ${if (model.contextLength > 0) model.contextLength else "Non communiquée"}")
                        append("\nStatut : ${if (model.isFree) "Gratuit" else "Payant"}\nDisponibilité : présent dans le catalogue actuel")
                        append("\nLimites connues : selon le fournisseur, non détaillées par le catalogue")
                        append("\nTemps observé : ${observed?.let { "$it ms (mesure locale approximative)" } ?: "Pas encore mesuré"}")
                    }
                    AlertDialog.Builder(this).setTitle("Suivi OpenRouter")
                        .setMessage("Consommation : ${"%.2f".format(usage)}\nLimite restante : $remaining\nUtilisation : ${if (percent < 0) "Non disponible" else "$percent %"}$details\n\nLes seuils de rappel sont vérifiés lorsque l'application actualise les informations du compte.")
                        .setPositiveButton("OK", null).show()
                    if (percent >= 50) notifyQuota(percent)
                    statusText.text = "Suivi des quotas actualisé"
                }
            } catch (e: Exception) { runOnUiThread { statusText.text = "Suivi indisponible : ${e.message}" } }
        }
    }

    private fun refreshUsageQuietly() {
        val key = keyStore.readApiKey() ?: return
        executor.execute {
            try {
                val response = OpenRouterClient(key).getKeyUsage()
                val data = response.optJSONObject("data") ?: response
                val limit = data.optDouble("limit", Double.NaN)
                val usage = data.optDouble("usage", 0.0)
                if (!limit.isNaN() && limit > 0) {
                    val percent = ((usage / limit) * 100).roundToInt()
                    val threshold = when { percent >= 100 -> 100; percent >= 50 -> 50; percent >= 20 -> 20; else -> 0 }
                    val old = prefs.getInt("quota_threshold", 0)
                    if (threshold > old) { prefs.edit().putInt("quota_threshold", threshold).apply(); notifyQuota(percent) }
                    if (percent < 20) prefs.edit().putInt("quota_threshold", 0).apply()
                }
            } catch (_: Exception) {}
        }
    }

    @Suppress("DEPRECATION")
    private fun notifyQuota(percent: Int) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notification = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(this, "qoriva_quota") else android.app.Notification.Builder(this)
        notification.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("QORIVA — suivi du quota")
            .setContentText("Utilisation OpenRouter : $percent %. Consulte les paramètres de suivi.")
            .setAutoCancel(true)
        manager.notify(2301, notification.build())
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel("qoriva_quota", "Suivi des quotas", NotificationManager.IMPORTANCE_DEFAULT)
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    private fun showAttachmentInfo() {
        AlertDialog.Builder(this).setTitle("Pièces jointes")
            .setMessage("L'interface de sélection de fichier sera ajoutée dans une prochaine version. Tu peux déjà demander du code, de l'analyse et de la recherche textuelle.")
            .setPositiveButton("OK", null).show()
    }

    private fun showAbout() {
        AlertDialog.Builder(this).setTitle("QORIVA")
            .setMessage("Plusieurs intelligences. Une seule expérience.\nVersion 0.3.0 — application Android locale connectée à OpenRouter.\nLes modèles gratuits sont filtrés par leurs identifiants et tarifs déclarés.")
            .setPositiveButton("OK", null).show()
    }

    private fun newChat() {
        chatId = store.createChat("Nouvelle conversation")
        conversation.removeAllViews()
        toast("Nouvelle conversation")
    }

    private fun startOpenRouterLogin() {
        val verifierBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val verifier = Base64.encodeToString(verifierBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val challenge = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val state = Base64.encodeToString(ByteArray(24).also { SecureRandom().nextBytes(it) }, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        pendingVerifier = verifier; pendingState = state
        getSharedPreferences("qoriva_oauth", MODE_PRIVATE).edit().putString("verifier", verifier).putString("state", state).apply()
        val callback = "qoriva://oauth/callback"
        val uri = Uri.parse("https://openrouter.ai/auth").buildUpon()
            .appendQueryParameter("callback_url", callback).appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256").appendQueryParameter("key_label", "QORIVA Android")
            .appendQueryParameter("state", state).build()
        startActivity(Intent(Intent.ACTION_VIEW, uri))
    }

    private fun handleOAuthCallback(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != "qoriva" || uri.host != "oauth" || uri.path != "/callback") return
        val code = uri.getQueryParameter("code")
        val returnedState = uri.getQueryParameter("state")
        val prefsOAuth = getSharedPreferences("qoriva_oauth", MODE_PRIVATE)
        val verifier = pendingVerifier ?: prefsOAuth.getString("verifier", null)
        val state = pendingState ?: prefsOAuth.getString("state", null)
        if (code.isNullOrBlank() || verifier.isNullOrBlank() || state.isNullOrBlank() || returnedState != state) {
            prefsOAuth.edit().clear().apply(); statusText.text = "Connexion refusée : vérification OAuth invalide."; return
        }
        prefsOAuth.edit().clear().apply()
        executor.execute {
            try {
                val connection = (URL("https://openrouter.ai/api/v1/auth/keys").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 20000; readTimeout = 30000; doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                val body = JSONObject().put("code", code).put("code_verifier", verifier).put("code_challenge_method", "S256")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val response = stream.bufferedReader().use { it.readText() }
                connection.disconnect()
                if (status !in 200..299) throw IllegalStateException("OpenRouter HTTP $status")
                val key = JSONObject(response).optString("key")
                if (!key.startsWith("sk-or-")) throw IllegalStateException("Clé absente dans la réponse.")
                keyStore.saveApiKey(key)
                runOnUiThread { refreshConnection(); loadModels(); toast("OpenRouter connecté.") }
            } catch (e: Exception) { runOnUiThread { statusText.text = "Échec OAuth : ${e.message}" } }
        }
    }

    private fun loadModels() {
        val key = keyStore.readApiKey() ?: return
        statusText.text = "Chargement des modèles…"
        executor.execute {
            try {
                val loaded = OpenRouterClient(key).getModels(includePaid = allowPaid)
                runOnUiThread {
                    models = loaded
                    if (selectedModel == null || models.none { it.id == selectedModel?.id }) selectedModel = models.firstOrNull { it.isFree } ?: models.firstOrNull()
                    modelButton.text = selectedModel?.name ?: "Aucun modèle"
                    statusText.text = "${models.size} modèles disponibles • ${if (allowPaid) "filtre payant autorisé" else "gratuit uniquement"}"
                }
            } catch (e: Exception) { runOnUiThread { statusText.text = "Catalogue indisponible : ${e.message}" } }
        }
    }

    private fun disconnect() {
        AlertDialog.Builder(this).setTitle("Déconnecter OpenRouter ?")
            .setMessage("La clé stockée localement sera supprimée.")
            .setNegativeButton("Annuler", null).setPositiveButton("Déconnecter") { _, _ ->
                keyStore.clear(); models = emptyList(); selectedModel = null; modelButton.text = "Modèle"; refreshConnection()
            }.show()
    }

    private fun refreshConnection() {
        val connected = keyStore.readApiKey() != null
        root.findViewWithTag<Button>("connection")?.text = if (connected) "Déconnecter OpenRouter" else "Connecter OpenRouter"
        statusText.text = if (connected) "OpenRouter connecté" else "Non connecté — connexion requise"
        modelButton.isEnabled = connected
    }

    private fun addMessage(message: String, user: Boolean): TextView {
        val view = TextView(this).apply {
            text = message; textSize = 15f; setTextColor(0xFFF1F1F1.toInt())
            setPadding(dp(15), dp(12), dp(15), dp(12))
            setBackgroundColor(if (user) 0xFF303030.toInt() else 0xFF171717.toInt())
        }
        val row = LinearLayout(this).apply {
            gravity = if (user) Gravity.END else Gravity.START
            setPadding(0, dp(6), 0, dp(6))
            addView(view, LinearLayout.LayoutParams(if (user) dp(300) else LinearLayout.LayoutParams.MATCH_PARENT, -2))
        }
        conversation.addView(row)
        return view
    }

    private fun button(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label; textSize = 13f; isAllCaps = false; setTextColor(0xFFF4F4F4.toInt())
        setBackgroundColor(0xFF292929.toInt()); setOnClickListener { action() }
    }
    private fun text(value: String, size: Float, bold: Boolean, color: Int = 0xFFF4F4F4.toInt()) = TextView(this).apply {
        text = value; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(5), 0, dp(5))
    }
    private fun space(v: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(v)) }
    private fun match() = LinearLayout.LayoutParams(-1, -2)
    private fun weight(w: Float) = LinearLayout.LayoutParams(0, dp(48), w)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handleOAuthCallback(intent) }
    override fun onDestroy() { executor.shutdown(); store.close(); super.onDestroy() }
}
