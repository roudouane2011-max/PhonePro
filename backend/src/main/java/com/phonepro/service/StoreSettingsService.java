package com.phonepro.service;

import com.phonepro.domain.model.SystemSetting;
import com.phonepro.domain.repository.SystemSettingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Store-scoped document/print settings (settings page, 2026-11-19).
 *
 * Values live in the existing system_settings key-value table; a key with no
 * row resolves to the DEFAULTS below, and every default is the behaviour the
 * application had before this feature existed, so a store that never opens
 * the settings page sees byte-identical receipts and contracts.
 */
@Service
@RequiredArgsConstructor
public class StoreSettingsService {

    public static final String KEY_RECEIPT_PAPER = "print.receipt.paper";
    public static final String KEY_RECEIPT_COPIES = "print.receipt.copies";
    public static final String KEY_RECEIPT_AUTO_PRINT = "print.receipt.autoPrint";
    public static final String KEY_RECEIPT_FOOTER = "receipt.footer.text";
    public static final String KEY_RECEIPT_SHOW_RC_NIF = "receipt.showRcNif";
    public static final String KEY_CONTRACT_CLAUSES = "contract.clauses.text";
    public static final String KEY_CONTRACT_FOOTER = "contract.footer.text";

    /** Receipt paper widths: the server receipt template has always been 80mm. */
    public static final Set<String> PAPER_SIZES = Set.of("mm80", "mm58", "a4");

    /**
     * The contract's legal declaration exactly as the 1.3.2 template renders
     * it (extracted byte-exact from the compiled template). When a store saves
     * its own clauses, the builder swaps this block for the saved text; the
     * surrounding structure, parties, signatures and thumbprint never change.
     */
    public static final String DEFAULT_CONTRACT_CLAUSES =
        "<strong>تصريح وإقرار بالملكية الكاملة:</strong><br>\n" +
        "      أصرّح أنا البائع المذكور أعلاه بكامل قواي العقلية والتصرفية والقانونية، بأنني المالك الحصري والشرعي للهاتف المذكور مواصفاته ورقم الـ IMEI الخاص به في هذا العقد. وأشهد بأن الجهاز غير مسروق وخالٍ من أي شبهة أو نزاع قضائي أو بلاغ بالسرقة لدى مصالح الأمن أو الدرك الوطني. كما أصرّح بصحة المعلومات والوثائق المقدمة، وأتحمل المسؤولية الجزائية والمدنية الكاملة وفقاً للمواد القانونية السارية في الجمهورية الجزائرية الديمقراطية الشعبية في حال ثبت خلاف ذلك.";

    public static final Map<String, String> DEFAULTS = new LinkedHashMap<>();
    public static final Map<String, String> DESCRIPTIONS = new LinkedHashMap<>();

    static {
        DEFAULTS.put(KEY_RECEIPT_PAPER, "mm80");
        DEFAULTS.put(KEY_RECEIPT_COPIES, "1");
        DEFAULTS.put(KEY_RECEIPT_AUTO_PRINT, "false");
        DEFAULTS.put(KEY_RECEIPT_FOOTER, "");
        DEFAULTS.put(KEY_RECEIPT_SHOW_RC_NIF, "false");
        DEFAULTS.put(KEY_CONTRACT_CLAUSES, DEFAULT_CONTRACT_CLAUSES);
        DEFAULTS.put(KEY_CONTRACT_FOOTER, "");

        DESCRIPTIONS.put(KEY_RECEIPT_PAPER, "حجم ورق وصل الاستلام");
        DESCRIPTIONS.put(KEY_RECEIPT_COPIES, "عدد نسخ طباعة الوصل");
        DESCRIPTIONS.put(KEY_RECEIPT_AUTO_PRINT, "طباعة الوصل تلقائياً عند فتحه");
        DESCRIPTIONS.put(KEY_RECEIPT_FOOTER, "نص تذييل وصل الاستلام");
        DESCRIPTIONS.put(KEY_RECEIPT_SHOW_RC_NIF, "إظهار السجل التجاري والرقم الجبائي في الوصل");
        DESCRIPTIONS.put(KEY_CONTRACT_CLAUSES, "نص الإقرار والتصريح الشرفي في عقد الشراء");
        DESCRIPTIONS.put(KEY_CONTRACT_FOOTER, "نص تذييل عقد الشراء");
    }

    private final SystemSettingRepository settingRepository;

    /** All settings for the store: stored rows merged over the defaults. */
    @Transactional(readOnly = true)
    public Map<String, String> resolveAll(UUID storeId) {
        Map<String, String> resolved = new LinkedHashMap<>(DEFAULTS);
        if (storeId != null) {
            for (SystemSetting row : settingRepository.findByStoreId(storeId)) {
                if (resolved.containsKey(row.getSettingKey()) && row.getSettingValue() != null) {
                    resolved.put(row.getSettingKey(), row.getSettingValue());
                }
            }
        }
        return resolved;
    }

    /** One resolved setting (default when the store never saved it). */
    @Transactional(readOnly = true)
    public String get(UUID storeId, String key) {
        if (storeId != null) {
            var row = settingRepository.findByStoreIdAndSettingKey(storeId, key);
            if (row.isPresent() && row.get().getSettingValue() != null) {
                return row.get().getSettingValue();
            }
        }
        return DEFAULTS.get(key);
    }

    public boolean getBoolean(UUID storeId, String key) {
        return "true".equals(get(storeId, key));
    }

    /**
     * Batch-save after validating every entry. Unknown keys and invalid
     * values abort the whole batch with a 400 (IllegalArgumentException).
     */
    @Transactional
    public Map<String, String> saveAll(UUID storeId, Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException("لا توجد إعدادات لحفظها.");
        }
        Map<String, String> cleaned = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : values.entrySet()) {
            cleaned.put(e.getKey(), validate(e.getKey(), e.getValue()));
        }
        for (Map.Entry<String, String> e : cleaned.entrySet()) {
            SystemSetting row = settingRepository.findByStoreIdAndSettingKey(storeId, e.getKey())
                    .orElseGet(() -> SystemSetting.builder()
                            .storeId(storeId)
                            .settingKey(e.getKey())
                            .description(DESCRIPTIONS.get(e.getKey()))
                            .build());
            row.setSettingValue(e.getValue());
            settingRepository.save(row);
        }
        return resolveAll(storeId);
    }

    /** Validate + normalize one value; throws IllegalArgumentException (400). */
    public String validate(String key, String rawValue) {
        if (!DEFAULTS.containsKey(key)) {
            throw new IllegalArgumentException("إعداد غير معروف: " + key);
        }
        String value = rawValue == null ? "" : rawValue;
        switch (key) {
            case KEY_RECEIPT_PAPER -> {
                value = value.trim();
                if (!PAPER_SIZES.contains(value)) {
                    throw new IllegalArgumentException("حجم الورق غير صالح: يجب أن يكون mm80 أو mm58 أو a4.");
                }
            }
            case KEY_RECEIPT_COPIES -> {
                value = value.trim();
                int copies;
                try {
                    copies = Integer.parseInt(value);
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("عدد النسخ يجب أن يكون رقماً بين 1 و 3.");
                }
                if (copies < 1 || copies > 3) {
                    throw new IllegalArgumentException("عدد النسخ يجب أن يكون بين 1 و 3.");
                }
                value = String.valueOf(copies);
            }
            case KEY_RECEIPT_AUTO_PRINT, KEY_RECEIPT_SHOW_RC_NIF -> {
                value = value.trim();
                if (!"true".equals(value) && !"false".equals(value)) {
                    throw new IllegalArgumentException("قيمة غير صالحة للإعداد " + key + ": يجب أن تكون true أو false.");
                }
            }
            case KEY_RECEIPT_FOOTER, KEY_CONTRACT_FOOTER -> {
                if (value.length() > 500) {
                    throw new IllegalArgumentException("نص التذييل طويل جداً (الحد الأقصى 500 حرف).");
                }
            }
            case KEY_CONTRACT_CLAUSES -> {
                if (value.isBlank()) {
                    throw new IllegalArgumentException("نص بنود العقد لا يمكن أن يكون فارغاً.");
                }
                if (value.length() > 20000) {
                    throw new IllegalArgumentException("نص بنود العقد طويل جداً (الحد الأقصى 20000 حرف).");
                }
            }
            default -> throw new IllegalArgumentException("إعداد غير معروف: " + key);
        }
        return value;
    }

    /** Escape a plain-text setting before it is rendered into document HTML. */
    public static String escapeHtml(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
