package com.hospital.backend.visit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import com.hospital.backend.patient.PatientService;
import com.hospital.backend.security.SecretBox;
import com.hospital.contract.CardProfile;
import java.sql.Types;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VisitService {
    private static final int EXAM_FEE = 150; // tiền khám, 150.000 đồng
    private static final DateTimeFormatter SAVED_FMT =
            DateTimeFormatter.ofPattern("HH:mm:ss dd/MM/yyyy").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    public record Drug(long medicineId, int quantity, String dosage, String overrideReason) {
    }

    public record Exam(String diagnosis, List<Drug> drugs, String allergies, String chronic) {
    }

    private final JdbcTemplate db;
    private final SecretBox box;
    private final PatientService patients;
    private final Audit audit;
    private final ObjectMapper json;

    public VisitService(JdbcTemplate db, SecretBox box, PatientService patients, Audit audit, ObjectMapper json) {
        this.db = db;
        this.box = box;
        this.patients = patients;
        this.audit = audit;
        this.json = json;
    }

    /** Nhân viên tiếp nhận. Có thẻ hay quên thẻ đều đi qua đây. */
    @Transactional
    public long open(String patientCode, String reason, String actor) {
        if (reason == null || reason.isBlank()) {
            throw ApiException.badRequest("Phải ghi lý do khám");
        }
        try {
            Long id = db.queryForObject("INSERT INTO visit (patient_id, reason) "
                    + "SELECT id, ? FROM patient WHERE code = ? RETURNING id", Long.class, reason.strip(), patientCode);
            audit.log(actor, "TIEP_NHAN", patientCode, "lượt khám " + id);
            return id;
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("Bệnh nhân đang có lượt khám chưa hoàn tất");
        } catch (EmptyResultDataAccessException e) {
            throw ApiException.notFound("Không tìm thấy bệnh nhân " + patientCode);
        }
    }

    /** Bác sĩ chỉ mở được hồ sơ của người đang chờ khám. Mỗi lần mở đều ghi nhật ký. */
    @Transactional
    public CardProfile openForDoctor(long visitId, String actor) {
        String code = waitingPatient(visitId, false);
        audit.log(actor, "XEM_HO_SO", code, "lượt khám " + visitId);
        return patients.profile(code);
    }

    /** Lưu nháp lượt khám đang WAITING (không tạo hóa đơn). Trả thời điểm máy chủ đã lưu. */
    @Transactional
    public Map<String, Object> saveDraft(long visitId, Exam draft, long doctorId, String actor) {
        waitingPatient(visitId, true);
        try {
            String raw = json.writeValueAsString(draft == null ? new Exam("", List.of(), "", "") : draft);
            byte[] enc = box.encrypt(raw, "visit|" + visitId + "|draft");
            java.sql.Timestamp ts = db.queryForObject(
                    "UPDATE visit SET draft_enc = ?, draft_saved_at = now(), doctor_id = coalesce(doctor_id, ?) "
                            + "WHERE id = ? RETURNING draft_saved_at",
                    java.sql.Timestamp.class,
                    new SqlParameterValue(Types.BINARY, enc), doctorId, visitId);
            String savedAt = ts == null ? "" : SAVED_FMT.format(ts.toInstant());
            return Map.of("savedAt", savedAt);
        } catch (Exception e) {
            throw new IllegalStateException("Không thể lưu nháp lượt khám", e);
        }
    }

    /** Đọc bản nháp đã lưu của lượt khám đang WAITING. */
    public Map<String, Object> loadDraft(long visitId) {
        waitingPatient(visitId, false);
        Map<String, Object> row = db.queryForMap(
                "SELECT draft_enc, to_char(draft_saved_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'HH24:MI:SS DD/MM/YYYY') AS \"savedAt\" "
                        + "FROM visit WHERE id = ?", visitId);
        byte[] enc = (byte[]) row.get("draft_enc");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("savedAt", row.get("savedAt"));
        if (enc == null) {
            out.put("draft", null);
            return out;
        }
        try {
            String raw = box.decrypt(enc, "visit|" + visitId + "|draft");
            out.put("draft", json.readValue(raw, Exam.class));
            return out;
        } catch (Exception e) {
            out.put("draft", null);
            return out;
        }
    }

    /** Lưu khám, kê đơn và tự lập hóa đơn trong cùng một transaction. */
    @Transactional
    public String finish(long visitId, Exam exam, long doctorId, String actor) {
        String code = waitingPatient(visitId, true);
        if (exam == null || exam.diagnosis() == null || exam.diagnosis().isBlank()) {
            throw ApiException.badRequest("Phải ghi chẩn đoán");
        }
        String newAllergies = exam.allergies() == null ? "" : exam.allergies().strip();
        String newChronic = exam.chronic() == null ? "" : exam.chronic().strip();
        CardProfile before = patients.profile(code);
        if (!before.allergies().equals(newAllergies) || !before.chronic().equals(newChronic)) {
            patients.updateMedical(code, newAllergies, newChronic, actor);
        }
        // So với dị ứng MỚI, vì bác sĩ có thể vừa thêm
        List<String> allergies = split(patients.profile(code).allergies());

        int total = EXAM_FEE;
        List<Object[]> lines = new ArrayList<>();
        lines.add(new Object[]{"Tiền khám", 1, EXAM_FEE});
        List<Drug> drugs = exam.drugs() == null ? List.of() : exam.drugs();
        for (Drug d : drugs) {
            List<Map<String, Object>> r = db.queryForList(
                    "SELECT name, price, allergy_group FROM medicine WHERE id = ? AND active", d.medicineId());
            if (r.isEmpty() || d.quantity() < 1 || d.quantity() > 500 || d.dosage() == null || d.dosage().isBlank()) {
                throw ApiException.badRequest("Đơn thuốc không hợp lệ");
            }
            String name = (String) r.get(0).get("name");
            String group = (String) r.get(0).get("allergy_group");
            boolean risky = group != null && allergies.contains(group.toLowerCase());
            if (risky && (d.overrideReason() == null || d.overrideReason().isBlank())) {
                throw ApiException.conflict("Bệnh nhân dị ứng nhóm " + group + ". Muốn kê " + name + " phải ghi lý do");
            }
            db.update("INSERT INTO prescription_item (visit_id, medicine_id, quantity, dosage, override_reason) "
                    + "VALUES (?, ?, ?, ?, ?)", visitId, d.medicineId(), d.quantity(), d.dosage().strip(),
                    risky ? d.overrideReason().strip() : null);
            int price = (Integer) r.get(0).get("price"); // giá lấy từ CSDL, không nhận từ web
            lines.add(new Object[]{name, d.quantity(), price});
            total = Math.addExact(total, Math.multiplyExact(price, d.quantity()));
        }
        db.update("UPDATE visit SET status = 'WAIT_PAY', doctor_id = ?, diagnosis_enc = ?, "
                        + "draft_enc = NULL, draft_saved_at = NULL WHERE id = ?",
                doctorId,
                new SqlParameterValue(Types.BINARY, box.encrypt(exam.diagnosis().strip(), "visit|" + visitId + "|diagnosis")),
                visitId);
        String invoice = "HD" + String.format("%06d",
                db.queryForObject("SELECT nextval('seq_invoice')", Long.class));
        Long invoiceId = db.queryForObject("INSERT INTO invoice (code, visit_id, total) VALUES (?, ?, ?) RETURNING id",
                Long.class, invoice, visitId, total);
        for (Object[] l : lines) {
            db.update("INSERT INTO invoice_item (invoice_id, name, quantity, price) VALUES (?, ?, ?, ?)",
                    invoiceId, l[0], l[1], l[2]);
        }
        audit.log(actor, "KHAM_XONG", code, "hóa đơn " + invoice);
        return invoice;
    }

    private String waitingPatient(long visitId, boolean lock) {
        List<String> r = db.queryForList("SELECT p.code FROM visit v JOIN patient p ON p.id = v.patient_id "
                + "WHERE v.id = ? AND v.status = 'WAITING'" + (lock ? " FOR UPDATE OF v" : ""), String.class, visitId);
        if (r.isEmpty()) {
            throw ApiException.forbidden("Bệnh nhân này không có trong danh sách chờ khám");
        }
        return r.get(0);
    }

    static List<String> split(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return Arrays.stream(text.split(",")).map(s -> s.strip().toLowerCase()).filter(s -> !s.isEmpty()).toList();
    }
}
