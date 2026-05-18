package com.hastro.mira;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/mira")
@CrossOrigin(origins = "*") 
public class MiraController {

    @Value("${gemini.api.key}") // application.properties dosyasından Gemini API anahtarını çeken değişken
    private String myApiKey;

    // Veritabanı olarak kullanılan JSON dosyasının yolu
    private static final java.nio.file.Path DATA_FILE = Paths.get("users.json");

    // ==========================================
    // 1. KİMLİK DOĞRULAMA (AUTH) İŞLEMLERİ
    // ==========================================

    @PostMapping("/auth/register")
    public ResponseEntity<?> register(@RequestBody Map<String, String> payload) {
        String username = payload.get("username");
        String password = payload.get("password");

        if (username == null || password == null || username.trim().isEmpty()) {
            return ResponseEntity.badRequest().body("Kullanıcı adı ve şifre boş olamaz.");
        }

        JSONObject allData = loadData();
        if (allData.has(username)) {
            return ResponseEntity.badRequest().body("Bu kullanıcı adı zaten alınmış.");
        }

        // Yeni kullanıcı için sıfırdan veritabanı "odası" (cüzdan) oluşturuluyor
        JSONObject newUser = new JSONObject()
                .put("password", password)
                .put("transactions", new JSONArray())
                .put("goals", new JSONArray());

        allData.put(username, newUser);
        saveData(allData);
        return ResponseEntity.ok("Kayıt başarılı! Giriş yapabilirsiniz.");
    }

    @PostMapping("/auth/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> payload) {
        String username = payload.get("username");
        String password = payload.get("password");

        JSONObject allData = loadData();
        if (!allData.has(username)) {
            return ResponseEntity.status(401).body("Kullanıcı bulunamadı.");
        }

        JSONObject user = allData.getJSONObject(username);
        if (!user.optString("password", "").equals(password)) {
            return ResponseEntity.status(401).body("Hatalı şifre.");
        }

        return ResponseEntity.ok("Giriş başarılı.");
    }

    // ==========================================
    // 2. DIŞ API ENTEGRASYONLARI (PİYASA)
    // ==========================================

    @GetMapping("/markets")
    public ResponseEntity<?> getMarkets() {
        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://finans.truncgil.com/today.json"))
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            
            return ResponseEntity.ok().body(response.body());
        } catch (Exception e) {
            return ResponseEntity.status(500).body("{\"error\": \"Piyasa verileri alınamadı\"}");
        }
    }

    // ==========================================
    // 3. YAPAY ZEKA (GEMINI) SOHBET VE İŞLEM MOTORU
    // ==========================================

    @PostMapping("/chat")
    public ResponseEntity<?> chat(
            @RequestHeader(value = "Mira-User", required = false) String username,
            @RequestBody String userMessage) {
        try {
            if (username == null || username.trim().isEmpty()) {
                username = "TestUser";
            }

            JSONObject allData = loadData();

            // Kullanıcı veritabanında yoksa anında yeni profil oluşturan kısım
            if (!allData.has(username)) {
                JSONObject newUser = new JSONObject()
                        .put("password", "1234")
                        .put("transactions", new JSONArray())
                        .put("goals", new JSONArray());
                allData.put(username, newUser);
                saveData(allData);
            }

            JSONObject userData = allData.getJSONObject(username);
            
            //LLM modeline kullanıcının hassas verilerini göndermeyi engelleyen kısım
            JSONObject sanitizedUserData = new JSONObject(userData.toString());
            sanitizedUserData.remove("password"); 
            sanitizedUserData.remove("apiKey");   
            sanitizedUserData.remove("myApiKey");
            
            // Gemini için sistem yönergesi (prompt)
            String systemPrompt = "Sen MIRA, minimalist bir finansal asistansın.\n"
                    + "1. GIDER/GELIR: ACTION_JSON:[{\"amount\": MIKTAR, \"category\": \"KATEGORI\", \"type\": \"GIDER veya GELIR\"}]\n"
                    + "2. HEDEF EKLE/GÜNCELLE: GOAL_JSON:[{\"name\": \"HEDEF_ADI\", \"amount\": MIKTAR}]\n"
                    + "3. HEDEF SİL: DELETE_GOAL_JSON:[{\"name\": \"HEDEF_ADI\"}]\n"
                    + "Kullanıcı Verisi: " + sanitizedUserData.toString();

            JSONObject body = new JSONObject().put("contents", new JSONArray().put(new JSONObject()
                    .put("parts", new JSONArray().put(new JSONObject().put("text", systemPrompt + "\nKullanıcı: " + userMessage)))));

            // Gemini API'ye istek at
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent?key=" + myApiKey.trim()))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            JSONObject resJson = new JSONObject(response.body());

            if (!resJson.has("candidates")) {
                return ResponseEntity.ok("MIRA şu an cevap veremiyor.");
            }

            // LLM'in verdiği yanıtı ayrıştırma 
            String aiResponse = resJson.getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text");
            
            String cleanResponse = aiResponse;
            boolean dataChanged = false;
            JSONArray currentGoals = userData.getJSONArray("goals");

            // --- AKSİYON 1: HEDEF SİLME ---
            if (aiResponse.contains("DELETE_GOAL_JSON:")) {
                String jsonPart = extractJsonArray(aiResponse, "DELETE_GOAL_JSON:");
                if (jsonPart != null) {
                    JSONArray deleteList = new JSONArray(jsonPart);
                    for (int i = 0; i < deleteList.length(); i++) {
                        String targetName = deleteList.getJSONObject(i).getString("name");
                        for (int j = currentGoals.length() - 1; j >= 0; j--) {
                            if (currentGoals.getJSONObject(j).getString("name").equalsIgnoreCase(targetName)) {
                                currentGoals.remove(j);
                                dataChanged = true;
                            }
                        }
                    }
                }
            }

            // --- AKSİYON 2: HEDEF EKLEME / GÜNCELLEME ---
            if (aiResponse.contains("GOAL_JSON:")) {
                String jsonPart = extractJsonArray(aiResponse, "GOAL_JSON:");
                if (jsonPart != null) {
                    JSONArray incomingGoals = new JSONArray(jsonPart);
                    for (int i = 0; i < incomingGoals.length(); i++) {
                        JSONObject newGoal = incomingGoals.getJSONObject(i);
                        // Fiyat 'price' olarak geldiyse 'amount'a çevir
                        if (!newGoal.has("amount") && newGoal.has("price")) {
                            newGoal.put("amount", newGoal.get("price"));
                        }
                        newGoal.put("date", java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")));

                        String newGoalName = newGoal.getString("name");
                        boolean exists = false;

                        for (int j = 0; j < currentGoals.length(); j++) {
                            if (currentGoals.getJSONObject(j).getString("name").equalsIgnoreCase(newGoalName)) {
                                currentGoals.put(j, newGoal);
                                exists = true;
                                break;
                            }
                        }
                        if (!exists) {
                            currentGoals.put(newGoal);
                        }
                        dataChanged = true;
                    }
                }
            }

            // --- AKSİYON 3: YENİ HARCAMA/GELİR EKLEME ---
            if (aiResponse.contains("ACTION_JSON:")) {
                String jsonPart = extractJsonArray(aiResponse, "ACTION_JSON:");
                if (jsonPart != null) {
                    JSONArray actionList = new JSONArray(jsonPart);
                    for (int i = 0; i < actionList.length(); i++) {
                        saveSingleTx(userData.getJSONArray("transactions"), actionList.getJSONObject(i));
                    }
                    dataChanged = true;
                }
            }

            if (dataChanged) {
                saveData(allData);
            }

            String[] markers = {"GOAL_JSON:", "DELETE_GOAL_JSON:", "ACTION_JSON:", "DATA_START", "```json", "```"};
            for (String marker : markers) {
                if (cleanResponse.contains(marker)) {
                    cleanResponse = cleanResponse.split(marker)[0].trim();
                }
            }

            return ResponseEntity.ok(cleanResponse.isEmpty() ? "İşlem tamamlandı." : cleanResponse);

        } catch (Exception e) {
            return ResponseEntity.ok("Sistem hatası: " + e.getMessage());
        }
    }

    // ===================================
    // 4. TEMEL İŞLEMLER (SİL, ÇEK, YÜKLE)
    // ===================================

    @DeleteMapping("/goal/{index}")
    public ResponseEntity<?> deleteGoal(@RequestHeader(value = "Mira-User", required = false) String username, @PathVariable int index) {
        try {
            if (username == null || username.trim().isEmpty()) {
                return ResponseEntity.status(401).body("Oturum bilgisi bulunamadı.");
            }

            JSONObject allData = loadData();
            JSONObject userData = getUserData(username, allData);
            
            if (userData == null || !userData.has("goals")) {
                return ResponseEntity.badRequest().body("Geçersiz işlem veya hedef bulunamadı.");
            }

            JSONArray goals = userData.getJSONArray("goals");
            if (index >= 0 && index < goals.length()) {
                goals.remove(index);
                saveData(allData);
                return ResponseEntity.ok().body("Hedef başarıyla silindi.");
            }

            return ResponseEntity.badRequest().body("Geçersiz hedef sırası.");
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("Sunucu hatası: " + e.getMessage());
        }
    }

    @GetMapping("/data")
    public ResponseEntity<?> getData(@RequestHeader(value = "Mira-User", required = false) String username) {
        try {
            if (username == null || username.trim().isEmpty()) username = "TestUser";

            JSONObject all = loadData();
            if (!all.has(username)) {
                JSONObject newUser = new JSONObject()
                        .put("password", "1234")
                        .put("transactions", new JSONArray())
                        .put("goals", new JSONArray());
                all.put(username, newUser);
                saveData(all);
            }

            // Hassas veriler filtrelenerek frontend'e yollanıyor
            JSONObject sanitizedUser = new JSONObject(all.getJSONObject(username).toString());
            sanitizedUser.remove("password");

            return ResponseEntity.ok(sanitizedUser.toString());
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("Veri işlenirken hata oluştu.");
        }
    }

    @PostMapping("/import")
    public ResponseEntity<?> importData(
            @RequestHeader(value = "Mira-User", required = false) String username,
            @RequestBody String importedJsonRaw) {
        try {
            if (username == null || username.trim().isEmpty()) {
                return ResponseEntity.status(401).body("Oturum bilgisi bulunamadı.");
            }

            JSONObject importedData = new JSONObject(importedJsonRaw);
            JSONArray importedTransactions = importedData.optJSONArray("transactions");
            JSONArray importedGoals = importedData.optJSONArray("goals");

            if (importedTransactions == null && importedGoals == null) {
                return ResponseEntity.badRequest().body("Geçersiz dosya formatı.");
            }

            JSONObject allData = loadData();
            if (!allData.has(username)) {
                allData.put(username, new JSONObject().put("password", "1234"));
            }

            JSONObject userData = allData.getJSONObject(username);
            
            // Eski verilerin üzerine direkt yeni veriyi yazıyoruz
            userData.put("transactions", importedTransactions != null ? importedTransactions : new JSONArray());
            userData.put("goals", importedGoals != null ? importedGoals : new JSONArray());

            allData.put(username, userData);
            saveData(allData);

            return ResponseEntity.ok("Eski veriler silindi ve yedek başarıyla yüklendi!");
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("İçe aktarma hatası: " + e.getMessage());
        }
    }

    // =====================
    // 5. YARDIMCI METOTLAR 
    // =====================

    private JSONObject getUserData(String username, JSONObject allData) {
        if (username == null || username.trim().isEmpty() || !allData.has(username)) return null;
        return allData.getJSONObject(username);
    }

    private JSONObject loadData() {
        try {
            if (!Files.exists(DATA_FILE)) return new JSONObject();
            return new JSONObject(Files.readString(DATA_FILE));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private void saveData(JSONObject data) {
        try {
            Files.writeString(DATA_FILE, data.toString(4));
        } catch (Exception e) {
            // Loglama eklenebilir
        }
    }

    private void saveSingleTx(JSONArray transactions, JSONObject action) {
        JSONObject newTx = new JSONObject()
                .put("category", action.optString("category", "Genel"))
                .put("amount", action.optDouble("amount", 0.0))
                .put("type", action.optString("type", "GIDER").toUpperCase())
                .put("date", java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
        transactions.put(newTx);
    }

    private String extractJsonArray(String text, String tag) {
        try {
            int tagIndex = text.indexOf(tag);
            if (tagIndex == -1) return null;
            
            String rest = text.substring(tagIndex + tag.length()).trim();
            int start = rest.indexOf("[");
            int end = rest.indexOf("]");
            
            if (start != -1 && end != -1) {
                return rest.substring(start, end + 1);
            }
        } catch (Exception e) {
        }
        return null;
    }
}