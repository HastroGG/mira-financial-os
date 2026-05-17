package com.hastro.mira;

import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Paths;

@RestController
@RequestMapping("/api/mira")
@CrossOrigin(origins = "*")
public class MiraController {

    @Value("${gemini.api.key}")
    private String myApiKey;

    private static final java.nio.file.Path DATA_FILE = Paths.get("users.json");

    // --- AUTHENTICATION (GİRİŞ / KAYIT) ---
    @PostMapping("/auth/register")
    public ResponseEntity<?> register(@RequestBody java.util.Map<String, String> payload) {
        String username = payload.get("username");
        String password = payload.get("password");

        if (username == null || password == null || username.trim().isEmpty()) {
            return ResponseEntity.badRequest().body("Kullanıcı adı ve şifre boş olamaz.");
        }

        JSONObject allData = loadData();
        if (allData.has(username)) {
            return ResponseEntity.badRequest().body("Bu kullanıcı adı zaten alınmış.");
        }

        // Yeni kullanıcı için sıfırdan cüzdan oluştur
        JSONObject newUser = new JSONObject()
                .put("password", password) // Not: Şimdilik düz metin tutuyoruz, ileride şifreleyeceğiz
                .put("transactions", new JSONArray())
                .put("goals", new JSONArray());

        allData.put(username, newUser);
        saveData(allData);
        return ResponseEntity.ok("Kayıt başarılı! Giriş yapabilirsiniz.");
    }

    @PostMapping("/auth/login")
    public ResponseEntity<?> login(@RequestBody java.util.Map<String, String> payload) {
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

    // --- YARDIMCI METOT: KULLANICIYI GETİR ---
    // Eğer Header'da kullanıcı adı yoksa işlemi reddet
    private JSONObject getUserData(String username, JSONObject allData) {
        if (username == null || username.trim().isEmpty() || !allData.has(username)) {
            return null;
        }
        return allData.getJSONObject(username);
    }

    // --- PİYASA VERİLERİ ---
    @GetMapping("/markets")
    public ResponseEntity<?> getMarkets() {
        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://finans.truncgil.com/today.json")).GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return ResponseEntity.ok().body(response.body());
        } catch (Exception e) {
            return ResponseEntity.status(500).body("{\"error\": \"Veri alınamadı\"}");
        }
    }

    // --- HEDEF SİLME ---
    @DeleteMapping("/goal/{index}")
    public ResponseEntity<?> deleteGoal(@RequestHeader(value = "Mira-User", required = false) String username, @PathVariable int index) {
        try {
            // 1. Oturum kontrolü
            if (username == null || username.trim().isEmpty()) {
                return ResponseEntity.status(401).body("Oturum bilgisi sunucuya ulaşmadı. Lütfen tekrar giriş yapın.");
            }

            JSONObject allData = loadData();
            JSONObject userData = getUserData(username, allData);
            if (userData == null) {
                return ResponseEntity.status(401).body("Geçersiz veya bulunamayan kullanıcı oturumu.");
            }

            // 2. Hedef listesi var mı kontrolü
            if (!userData.has("goals")) {
                return ResponseEntity.badRequest().body("Silinecek herhangi bir hedef bulunamadı.");
            }

            JSONArray goals = userData.getJSONArray("goals");

            // 3. Index sınır kontrolü
            if (index >= 0 && index < goals.length()) {
                goals.remove(index);
                saveData(allData);
                return ResponseEntity.ok().body("Hedef başarıyla silindi.");
            }

            return ResponseEntity.badRequest().body("Geçersiz hedef sırası. Liste güncellenmiş olabilir.");
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("Sunucu hatası: " + e.getMessage());
        }
    }

    // --- MIRA CHAT (YAPAY ZEKA) ---
    @PostMapping("/chat")
    public ResponseEntity<?> chat(@RequestHeader("Mira-User") String username, @RequestBody String userMessage) {
        try {
            JSONObject allData = loadData();
            JSONObject userData = getUserData(username, allData);
            if (userData == null) {
                return ResponseEntity.status(401).body("Lütfen önce giriş yapın.");
            }

            String systemPrompt = "Sen MIRA, minimalist bir finansal asistansın.\n"
                    + "1. GIDER/GELIR: ACTION_JSON:[{\"amount\": MIKTAR, \"category\": \"KATEGORI\", \"type\": \"GIDER veya GELIR\"}]\n"
                    + "2. HEDEF EKLE/GÜNCELLE: GOAL_JSON:[{\"name\": \"HEDEF_ADI\", \"amount\": MIKTAR}]\n"
                    + "3. HEDEF SİL: DELETE_GOAL_JSON:[{\"name\": \"HEDEF_ADI\"}]\n" // AI'a silmeyi öğrettik!
                    + "Kullanıcı Verisi: " + userData.toString();

            JSONObject body = new JSONObject().put("contents", new JSONArray().put(new JSONObject()
                    .put("parts", new JSONArray().put(new JSONObject().put("text", systemPrompt + "\nKullanıcı: " + userMessage)))));

            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent?key=" + myApiKey.trim()))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            JSONObject resJson = new JSONObject(response.body());

            if (!resJson.has("candidates")) {
                return ResponseEntity.ok("MIRA şu an cevap veremiyor.");
            }

            String aiResponse = resJson.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text");
            String cleanResponse = aiResponse;
            boolean dataChanged = false;
            JSONArray currentGoals = userData.getJSONArray("goals");

            // --- 1. HEDEF SİLME AKSİYONU ---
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

            // --- 2. HEDEF EKLEME / GÜNCELLEME AKSİYONU ---
            if (aiResponse.contains("GOAL_JSON:")) {
                String jsonPart = extractJsonArray(aiResponse, "GOAL_JSON:");
                if (jsonPart != null) {
                    JSONArray incomingGoals = new JSONArray(jsonPart);
                    for (int i = 0; i < incomingGoals.length(); i++) {
                        JSONObject newGoal = incomingGoals.getJSONObject(i);
                        if (!newGoal.has("amount") && newGoal.has("price")) {
                            newGoal.put("amount", newGoal.get("price"));
                        }
                        newGoal.put("date", java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")));

                        String newGoalName = newGoal.getString("name");
                        boolean exists = false;

                        // Eğer hedef zaten varsa üzerine yaz (Mükerrer kaydı engeller)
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

            // --- 3. HARCAMA AKSİYONU ---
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

            // Ham JSON çıktılarını terminal temizliği için maskele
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

    private String extractJsonArray(String text, String tag) {
        try {
            int tagIndex = text.indexOf(tag);
            if (tagIndex == -1) {
                return null;
            }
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

    private void saveSingleTx(JSONArray transactions, JSONObject action) {
        JSONObject newTx = new JSONObject()
                .put("category", action.optString("category", "Genel"))
                .put("amount", action.optDouble("amount", 0.0))
                .put("type", action.optString("type", "GIDER").toUpperCase())
                .put("date", java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
        transactions.put(newTx);
    }

    // --- VERİ ÇEKME ---
    // --- VERİ ÇEKME (ŞİFREDEN ARINDIRILMIŞ) ---
    @GetMapping("/data")
    public ResponseEntity<?> getData(@RequestHeader(value = "Mira-User", required = false) String username) {
        try {
            if (username == null || username.trim().isEmpty()) {
                return ResponseEntity.status(401).body("Oturum bilgisi eksik. Lütfen tekrar giriş yapın.");
            }

            JSONObject all = loadData();
            JSONObject user = getUserData(username, all);
            if (user == null) {
                return ResponseEntity.status(401).body("Geçersiz oturum.");
            }

            // KRİTİK GÜNCELLEME: Verinin bir kopyasını oluşturup şifre alanını siliyoruz.
            // Böylece şifre sunucudan asla dışarı sızmaz ve dışa aktarma dosyasında yer almaz.
            JSONObject sanitizedUser = new JSONObject(user.toString());
            sanitizedUser.remove("password");

            return ResponseEntity.ok(sanitizedUser.toString());
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("Veri işlenirken hata oluştu: " + e.getMessage());
        }
    }

    private JSONObject loadData() {
        try {
            if (!Files.exists(DATA_FILE)) {
                return new JSONObject();
            }
            return new JSONObject(Files.readString(DATA_FILE));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private void saveData(JSONObject data) {
        try {
            Files.writeString(DATA_FILE, data.toString(4));
        } catch (Exception e) {
        }
    }
}
