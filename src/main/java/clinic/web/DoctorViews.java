package clinic.web;

import clinic.model.MedicalRecord;
import clinic.model.Patient;

import java.util.List;
import java.util.Map;

final class DoctorViews {
    private DoctorViews() {
    }

    static String patientsPage(RequestContext ctx, List<Patient> patients, String q) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<div class=\"page-head\"><div><h1>客户管理</h1>")
                .append("<p class=\"muted\">当前登录医生：<strong>").append(Html.escape(ctx.user.displayName))
                .append("</strong>。这里只显示归属于您的客户。</p></div>")
                .append("<a class=\"btn btn-primary\" href=\"/doctor/patients/new\">+ 新增客户</a></div>\n")
                .append("<div class=\"panel\">\n")
                .append("<form class=\"search-form\" method=\"get\" action=\"/doctor/patients\">")
                .append("<label class=\"sr-only\" for=\"patient-search\">检索客户</label>")
                .append("<input id=\"patient-search\" type=\"search\" name=\"q\" value=\"").append(Html.escape(q))
                .append("\" maxlength=\"100\" placeholder=\"按姓名、手机号或地址检索\">")
                .append("<button class=\"btn\" type=\"submit\">查询</button>");
        if (q != null && !q.isEmpty()) {
            sb.append("<a class=\"btn btn-ghost\" href=\"/doctor/patients\">清空</a>");
        }
        sb.append("</form>\n<div class=\"result-hint\">共 ").append(patients.size()).append(" 位客户");
        if (q != null && !q.isEmpty()) {
            sb.append("（关键词：").append(Html.escape(q)).append("）");
        }
        sb.append("</div>\n");
        if (patients.isEmpty()) {
            sb.append("<div class=\"empty-state\"><strong>")
                    .append(q != null && !q.isEmpty() ? "没有找到符合条件的客户" : "还没有客户")
                    .append("</strong><p>")
                    .append(q != null && !q.isEmpty() ? "可以调整检索关键词，或新增一位客户。" : "点击“新增客户”建立第一位归属您的客户。")
                    .append("</p><a class=\"btn btn-primary\" href=\"/doctor/patients/new\">+ 新增客户</a></div>\n");
        } else {
            sb.append("<div class=\"table-wrap\"><table>\n")
                    .append("<caption class=\"sr-only\">客户列表</caption><thead><tr>")
                    .append("<th scope=\"col\">姓名</th><th scope=\"col\">性别</th><th scope=\"col\">出生日期</th>")
                    .append("<th scope=\"col\">手机号</th><th scope=\"col\">联系地址</th><th scope=\"col\">状态</th>")
                    .append("<th scope=\"col\">病历数</th><th scope=\"col\">操作</th></tr></thead><tbody>\n");
            for (Patient p : patients) {
                String confirmDelete = p.recordCount > 0
                        ? "确定删除客户“" + p.name + "”吗？该客户仍有" + p.recordCount + "份病历，需先删除病历后才能删除客户。"
                        : "确定删除客户“" + p.name + "”吗？删除后不可恢复。";
                sb.append("<tr>")
                        .append("<td data-label=\"姓名\"><strong>").append(Html.escape(p.name)).append("</strong></td>")
                        .append("<td data-label=\"性别\">").append(Html.escape(p.gender)).append("</td>")
                        .append("<td data-label=\"出生日期\">").append(Html.escape(p.birthDate)).append("</td>")
                        .append("<td data-label=\"手机号\">").append(Html.escape(p.phone)).append("</td>")
                        .append("<td data-label=\"联系地址\">").append(Html.escape(p.address.isEmpty() ? "—" : p.address)).append("</td>")
                        .append("<td data-label=\"状态\">").append(Html.statusBadge(p.active)).append("</td>")
                        .append("<td data-label=\"病历数\">").append(p.recordCount).append("</td>")
                        .append("<td data-label=\"操作\"><div class=\"actions\">")
                        .append("<a class=\"btn btn-sm\" href=\"/doctor/patients/").append(p.id).append("/edit\">编辑</a>")
                        .append("<form method=\"post\" action=\"/doctor/patients/").append(p.id)
                        .append("/delete\" class=\"inline-form\" data-confirm=\"").append(Html.escape(confirmDelete))
                        .append("\">").append(Html.csrfField(ctx))
                        .append("<button type=\"submit\" class=\"btn btn-sm btn-danger\">删除</button></form>")
                        .append("</div></td></tr>\n");
            }
            sb.append("</tbody></table></div>\n");
        }
        sb.append("<p class=\"hint panel-note\">说明：客户归属由登录医生身份决定，不能查看或操作其他医生的客户；"
                + "停用客户不可用于新增或改选病历；存在病历的客户需先删除病历再删除。</p>\n</div>\n");
        return Html.page(ctx, "客户管理", "/doctor/patients", sb.toString());
    }

    static String patientFormPage(RequestContext ctx, boolean editing, int patientId,
                                  Map<String, String> values, Map<String, String> errors) {
        String formAction = editing ? "/doctor/patients/" + patientId + "/edit" : "/doctor/patients/new";
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<div class=\"page-head\"><div><h1>").append(editing ? "编辑客户" : "新增客户").append("</h1>")
                .append("<p class=\"muted\">带 <span class=\"req\">*</span> 的为必填项。客户自动归属于当前登录医生。</p>")
                .append("</div><a class=\"btn btn-ghost\" href=\"/doctor/patients\">返回列表</a></div>\n")
                .append("<section class=\"panel form-card\">\n")
                .append(Html.errorSummary(errors))
                .append("<form method=\"post\" action=\"").append(formAction).append("\" class=\"stack\" autocomplete=\"off\">\n")
                .append(Html.csrfField(ctx))
                .append("<div class=\"form-grid\">\n")
                .append("<div class=\"field\"><label for=\"name\">客户姓名 <span class=\"req\">*</span></label>")
                .append("<input id=\"name\" name=\"name\" type=\"text\" value=\"").append(Html.value(values, "name"))
                .append("\" required maxlength=\"30\" placeholder=\"请输入虚构客户姓名\">")
                .append(Html.fieldError(errors, "name")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"gender\">性别 <span class=\"req\">*</span></label>")
                .append("<select id=\"gender\" name=\"gender\" required>")
                .append(Html.option("男", "男", raw(values, "gender")))
                .append(Html.option("女", "女", raw(values, "gender")))
                .append(Html.option("其他", "其他", raw(values, "gender")))
                .append("</select>").append(Html.fieldError(errors, "gender")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"birthDate\">出生日期 <span class=\"req\">*</span></label>")
                .append("<input id=\"birthDate\" name=\"birthDate\" type=\"date\" value=\"")
                .append(Html.value(values, "birthDate")).append("\" required max=\"").append(Html.today()).append("\">")
                .append("<p class=\"hint\">不得晚于今天，且不早于 1900-01-01。</p>")
                .append(Html.fieldError(errors, "birthDate")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"phone\">手机号 <span class=\"req\">*</span></label>")
                .append("<input id=\"phone\" name=\"phone\" type=\"tel\" value=\"").append(Html.value(values, "phone"))
                .append("\" required maxlength=\"11\" inputmode=\"numeric\" placeholder=\"11位手机号\">")
                .append(Html.fieldError(errors, "phone")).append("</div>\n")
                .append("<div class=\"field full\"><label for=\"address\">联系地址</label>")
                .append("<input id=\"address\" name=\"address\" type=\"text\" value=\"").append(Html.value(values, "address"))
                .append("\" maxlength=\"120\" placeholder=\"选填，最多120个字符\">")
                .append(Html.fieldError(errors, "address")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"active\">客户状态 <span class=\"req\">*</span></label>")
                .append("<select id=\"active\" name=\"active\" required>")
                .append(Html.option("1", "正常（可用于病历）", raw(values, "active")))
                .append(Html.option("0", "停用（保留历史记录，不可用于新病历）", raw(values, "active")))
                .append("</select>")
                .append("<p class=\"hint\">停用后，该客户不能被新增或改选为病历客户。</p>")
                .append(Html.fieldError(errors, "active")).append("</div>\n")
                .append("</div>\n<div class=\"form-actions\">")
                .append("<button type=\"submit\" class=\"btn btn-primary\">保存客户信息</button>")
                .append("<a class=\"btn btn-ghost\" href=\"/doctor/patients\">取消</a>")
                .append("</div>\n</form>\n</section>\n");
        return Html.page(ctx, editing ? "编辑客户" : "新增客户", "/doctor/patients", sb.toString());
    }

    static String recordsPage(RequestContext ctx, List<MedicalRecord> records, String q) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<div class=\"page-head\"><div><h1>病历管理</h1>")
                .append("<p class=\"muted\">当前登录医生：<strong>").append(Html.escape(ctx.user.displayName))
                .append("</strong>。仅显示归属您的客户病历。</p></div>")
                .append("<a class=\"btn btn-primary\" href=\"/doctor/records/new\">+ 新增病历</a></div>\n")
                .append("<div class=\"panel\">\n")
                .append("<form class=\"search-form\" method=\"get\" action=\"/doctor/records\">")
                .append("<label class=\"sr-only\" for=\"record-search\">检索病历</label>")
                .append("<input id=\"record-search\" type=\"search\" name=\"q\" value=\"").append(Html.escape(q))
                .append("\" maxlength=\"100\" placeholder=\"按客户姓名、诊断、主诉或就诊日期检索\">")
                .append("<button class=\"btn\" type=\"submit\">查询</button>");
        if (q != null && !q.isEmpty()) {
            sb.append("<a class=\"btn btn-ghost\" href=\"/doctor/records\">清空</a>");
        }
        sb.append("</form>\n<div class=\"result-hint\">共 ").append(records.size()).append(" 份病历");
        if (q != null && !q.isEmpty()) {
            sb.append("（关键词：").append(Html.escape(q)).append("）");
        }
        sb.append("</div>\n");
        if (records.isEmpty()) {
            sb.append("<div class=\"empty-state\"><strong>")
                    .append(q != null && !q.isEmpty() ? "没有找到符合条件的病历" : "还没有病历记录")
                    .append("</strong><p>")
                    .append(q != null && !q.isEmpty() ? "可以调整检索关键词，或新增一份病历。" : "点击“新增病历”为归属您的有效客户录入第一份病历。")
                    .append("</p><a class=\"btn btn-primary\" href=\"/doctor/records/new\">+ 新增病历</a></div>\n");
        } else {
            sb.append("<div class=\"table-wrap\"><table class=\"records-table\">\n")
                    .append("<caption class=\"sr-only\">病历列表</caption><thead><tr>")
                    .append("<th scope=\"col\">就诊日期</th><th scope=\"col\">客户</th><th scope=\"col\">主诉</th>")
                    .append("<th scope=\"col\">诊断</th><th scope=\"col\">处方</th><th scope=\"col\">医嘱</th>")
                    .append("<th scope=\"col\">操作</th></tr></thead><tbody>\n");
            for (MedicalRecord r : records) {
                String confirmDelete = "确定删除客户“" + r.patientName + "”于" + r.visitDate + "的病历吗？删除后不可恢复。";
                sb.append("<tr>")
                        .append("<td data-label=\"就诊日期\" class=\"nowrap\">").append(Html.escape(r.visitDate)).append("</td>")
                        .append("<td data-label=\"客户\"><strong>").append(Html.escape(r.patientName)).append("</strong></td>")
                        .append("<td data-label=\"主诉\"><div class=\"cell-text\">").append(Html.escape(r.chiefComplaint)).append("</div></td>")
                        .append("<td data-label=\"诊断\"><div class=\"cell-text\">").append(Html.escape(r.diagnosis)).append("</div></td>")
                        .append("<td data-label=\"处方\"><div class=\"cell-text\">").append(Html.escape(r.prescription.isEmpty() ? "—" : r.prescription)).append("</div></td>")
                        .append("<td data-label=\"医嘱\"><div class=\"cell-text\">").append(Html.escape(r.notes.isEmpty() ? "—" : r.notes)).append("</div></td>")
                        .append("<td data-label=\"操作\"><div class=\"actions\">")
                        .append("<a class=\"btn btn-sm\" href=\"/doctor/records/").append(r.id).append("/edit\">编辑</a>")
                        .append("<form method=\"post\" action=\"/doctor/records/").append(r.id)
                        .append("/delete\" class=\"inline-form\" data-confirm=\"").append(Html.escape(confirmDelete))
                        .append("\">").append(Html.csrfField(ctx))
                        .append("<button type=\"submit\" class=\"btn btn-sm btn-danger\">删除</button></form>")
                        .append("</div></td></tr>\n");
            }
            sb.append("</tbody></table></div>\n");
        }
        sb.append("<p class=\"hint panel-note\">说明：新增或编辑病历时，所选客户必须归属于当前医生且状态为“正常”；"
                + "系统在业务层与数据库复合外键两层阻止跨医生错配。</p>\n</div>\n");
        return Html.page(ctx, "病历管理", "/doctor/records", sb.toString());
    }

    static String recordFormPage(RequestContext ctx, boolean editing, int recordId,
                                 Map<String, String> values, Map<String, String> errors,
                                 List<Patient> activePatients, boolean currentPatientInactive) {
        String formAction = editing ? "/doctor/records/" + recordId + "/edit" : "/doctor/records/new";
        String selectedPatient = raw(values, "patientId");
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<div class=\"page-head\"><div><h1>").append(editing ? "编辑病历" : "新增病历").append("</h1>")
                .append("<p class=\"muted\">带 <span class=\"req\">*</span> 的为必填项。只能选择当前医生名下状态正常的客户。</p>")
                .append("</div><a class=\"btn btn-ghost\" href=\"/doctor/records\">返回列表</a></div>\n")
                .append("<section class=\"panel form-card\">\n")
                .append(Html.errorSummary(errors));
        if (currentPatientInactive) {
            sb.append("<div class=\"alert alert-info\" role=\"status\">该病历原先关联的客户已停用，请改选状态正常的客户后再保存；"
                    + "如需继续使用原客户，请先到客户管理将其启用。</div>\n");
        }
        if (activePatients.isEmpty()) {
            sb.append("<div class=\"alert alert-info\" role=\"status\">当前没有状态正常的客户，无法保存病历。")
                    .append("<a href=\"/doctor/patients/new\">先去新增客户</a>，或到客户管理启用已有客户。</div>\n");
        }
        sb.append("<form method=\"post\" action=\"").append(formAction).append("\" class=\"stack\" autocomplete=\"off\">\n")
                .append(Html.csrfField(ctx))
                .append("<div class=\"form-grid\">\n")
                .append("<div class=\"field\"><label for=\"patientId\">客户 <span class=\"req\">*</span></label>")
                .append("<select id=\"patientId\" name=\"patientId\" required><option value=\"\">请选择客户</option>");
        for (Patient p : activePatients) {
            sb.append(Html.option(String.valueOf(p.id), p.name + "（" + p.phone + "）", selectedPatient));
        }
        sb.append("</select><p class=\"hint\">列表仅包含当前医生名下状态为“正常”的客户。</p>")
                .append(Html.fieldError(errors, "patientId")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"visitDate\">就诊日期 <span class=\"req\">*</span></label>")
                .append("<input id=\"visitDate\" name=\"visitDate\" type=\"date\" value=\"")
                .append(Html.value(values, "visitDate")).append("\" required max=\"").append(Html.today()).append("\">")
                .append("<p class=\"hint\">不得晚于今天，且不得早于所选客户的出生日期。</p>")
                .append(Html.fieldError(errors, "visitDate")).append("</div>\n")
                .append("<div class=\"field full\"><label for=\"chiefComplaint\">主诉 <span class=\"req\">*</span></label>")
                .append("<textarea id=\"chiefComplaint\" name=\"chiefComplaint\" required maxlength=\"200\" rows=\"2\"")
                .append(" placeholder=\"如：反复咳嗽伴咽痛3天\">").append(Html.escape(raw(values, "chiefComplaint")))
                .append("</textarea>").append(Html.fieldError(errors, "chiefComplaint")).append("</div>\n")
                .append("<div class=\"field full\"><label for=\"diagnosis\">诊断 <span class=\"req\">*</span></label>")
                .append("<textarea id=\"diagnosis\" name=\"diagnosis\" required maxlength=\"500\" rows=\"3\"")
                .append(" placeholder=\"如：急性上呼吸道感染\">").append(Html.escape(raw(values, "diagnosis")))
                .append("</textarea>").append(Html.fieldError(errors, "diagnosis")).append("</div>\n")
                .append("<div class=\"field full\"><label for=\"prescription\">处方</label>")
                .append("<textarea id=\"prescription\" name=\"prescription\" maxlength=\"1000\" rows=\"4\"")
                .append(" placeholder=\"选填，如药品名称、用法用量\">").append(Html.escape(raw(values, "prescription")))
                .append("</textarea>").append(Html.fieldError(errors, "prescription")).append("</div>\n")
                .append("<div class=\"field full\"><label for=\"notes\">医嘱</label>")
                .append("<textarea id=\"notes\" name=\"notes\" maxlength=\"1000\" rows=\"3\"")
                .append(" placeholder=\"选填，如复诊建议、注意事项\">").append(Html.escape(raw(values, "notes")))
                .append("</textarea>").append(Html.fieldError(errors, "notes")).append("</div>\n")
                .append("</div>\n<div class=\"form-actions\">")
                .append("<button type=\"submit\" class=\"btn btn-primary\">保存病历</button>")
                .append("<a class=\"btn btn-ghost\" href=\"/doctor/records\">取消</a>")
                .append("</div>\n</form>\n</section>\n");
        return Html.page(ctx, editing ? "编辑病历" : "新增病历", "/doctor/records", sb.toString());
    }

    private static String raw(Map<String, String> values, String key) {
        if (values == null) {
            return "";
        }
        String value = values.get(key);
        return value == null ? "" : value;
    }
}
