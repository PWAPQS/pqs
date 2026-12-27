package clinic.web;

import clinic.model.Doctor;
import clinic.model.Medicine;

import java.util.List;
import java.util.Map;

final class AdminViews {
    private AdminViews() {
    }

    static String doctorsPage(RequestContext ctx, List<Doctor> doctors, String q) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<div class=\"page-head\"><div><h1>医生管理</h1>")
                .append("<p class=\"muted\">维护医生档案与登录账号；医生可管理归属自己的客户和病历。</p></div>")
                .append("<a class=\"btn btn-primary\" href=\"/admin/doctors/new\">+ 新增医生</a></div>\n")
                .append("<div class=\"panel\">\n")
                .append("<form class=\"search-form\" method=\"get\" action=\"/admin/doctors\">")
                .append("<label class=\"sr-only\" for=\"doctor-search\">检索医生</label>")
                .append("<input id=\"doctor-search\" type=\"search\" name=\"q\" value=\"").append(Html.escape(q))
                .append("\" maxlength=\"100\" placeholder=\"按姓名、账号、专长或手机号检索\">")
                .append("<button class=\"btn\" type=\"submit\">查询</button>");
        if (q != null && !q.isEmpty()) {
            sb.append("<a class=\"btn btn-ghost\" href=\"/admin/doctors\">清空</a>");
        }
        sb.append("</form>\n<div class=\"result-hint\">共 ").append(doctors.size()).append(" 位医生");
        if (q != null && !q.isEmpty()) {
            sb.append("（关键词：").append(Html.escape(q)).append("）");
        }
        sb.append("</div>\n");
        if (doctors.isEmpty()) {
            sb.append("<div class=\"empty-state\"><strong>没有找到符合条件的医生</strong>")
                    .append("<p>可以调整检索关键词，或新增一位医生。</p>")
                    .append("<a class=\"btn btn-primary\" href=\"/admin/doctors/new\">+ 新增医生</a></div>\n");
        } else {
            sb.append("<div class=\"table-wrap\"><table>\n")
                    .append("<caption class=\"sr-only\">医生列表</caption><thead><tr>")
                    .append("<th scope=\"col\">姓名</th><th scope=\"col\">登录账号</th><th scope=\"col\">性别</th>")
                    .append("<th scope=\"col\">职称</th><th scope=\"col\">专长/科室</th><th scope=\"col\">手机号</th>")
                    .append("<th scope=\"col\">客户数</th><th scope=\"col\">账号状态</th><th scope=\"col\">操作</th>")
                    .append("</tr></thead><tbody>\n");
            for (Doctor d : doctors) {
                String confirmToggle = d.active
                        ? "确定停用医生“" + d.name + "”吗？停用后该医生将无法登录，已有会话立即失效，业务记录会保留。"
                        : "确定启用医生“" + d.name + "”吗？启用后该医生可重新登录。";
                String confirmDelete = "确定删除医生“" + d.name + "”吗？仅在没有客户时可删除，删除后不可恢复。";
                sb.append("<tr>")
                        .append("<td data-label=\"姓名\"><strong>").append(Html.escape(d.name)).append("</strong></td>")
                        .append("<td data-label=\"登录账号\"><code>").append(Html.escape(d.username)).append("</code></td>")
                        .append("<td data-label=\"性别\">").append(Html.escape(d.gender)).append("</td>")
                        .append("<td data-label=\"职称\">").append(Html.escape(d.title)).append("</td>")
                        .append("<td data-label=\"专长/科室\">").append(Html.escape(d.specialty)).append("</td>")
                        .append("<td data-label=\"手机号\">").append(Html.escape(d.phone)).append("</td>")
                        .append("<td data-label=\"客户数\">").append(d.patientCount).append("</td>")
                        .append("<td data-label=\"账号状态\">").append(Html.doctorStatusBadge(d.active)).append("</td>")
                        .append("<td data-label=\"操作\"><div class=\"actions\">")
                        .append("<a class=\"btn btn-sm\" href=\"/admin/doctors/").append(d.id).append("/edit\">编辑</a>")
                        .append("<form method=\"post\" action=\"/admin/doctors/").append(d.id)
                        .append("/toggle-active\" class=\"inline-form\" data-confirm=\"").append(Html.escape(confirmToggle))
                        .append("\">").append(Html.csrfField(ctx))
                        .append("<button type=\"submit\" class=\"btn btn-sm ")
                        .append(d.active ? "btn-warn" : "btn-ok").append("\">")
                        .append(d.active ? "停用" : "启用").append("</button></form>")
                        .append("<form method=\"post\" action=\"/admin/doctors/").append(d.id)
                        .append("/delete\" class=\"inline-form\" data-confirm=\"").append(Html.escape(confirmDelete))
                        .append("\">").append(Html.csrfField(ctx))
                        .append("<button type=\"submit\" class=\"btn btn-sm btn-danger\">删除</button></form>")
                        .append("</div></td></tr>\n");
            }
            sb.append("</tbody></table></div>\n");
        }
        sb.append("<p class=\"hint panel-note\">说明：停用医生会立即阻止其登录并使其当前会话失效，但不会删除其客户与病历；"
                + "删除医生仅在名下没有客户时可用。</p>\n</div>\n");
        return Html.page(ctx, "医生管理", "/admin/doctors", sb.toString());
    }

    static String doctorFormPage(RequestContext ctx, boolean editing, int doctorId,
                                 Map<String, String> values, Map<String, String> errors) {
        String formAction = editing ? "/admin/doctors/" + doctorId + "/edit" : "/admin/doctors/new";
        String cancelHref = "/admin/doctors";
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<div class=\"page-head\"><div><h1>").append(editing ? "编辑医生" : "新增医生").append("</h1>")
                .append("<p class=\"muted\">带 <span class=\"req\">*</span> 的为必填项；账号用于登录，档案用于业务展示。</p>")
                .append("</div><a class=\"btn btn-ghost\" href=\"").append(cancelHref).append("\">返回列表</a></div>\n")
                .append("<section class=\"panel form-card\">\n")
                .append(Html.errorSummary(errors))
                .append("<form method=\"post\" action=\"").append(formAction).append("\" class=\"stack\" autocomplete=\"off\">\n")
                .append(Html.csrfField(ctx))
                .append("<div class=\"form-grid\">\n")
                .append("<div class=\"field\"><label for=\"username\">登录账号 <span class=\"req\">*</span></label>")
                .append("<input id=\"username\" name=\"username\" type=\"text\" value=\"").append(Html.value(values, "username"))
                .append("\" required maxlength=\"30\" autocomplete=\"off\" placeholder=\"如 doctor11\">")
                .append("<p class=\"hint\">3-30位字母、数字或下划线，不区分大小写。</p>")
                .append(Html.fieldError(errors, "username")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"password\">登录密码")
                .append(editing ? "" : " <span class=\"req\">*</span>").append("</label>")
                .append("<input id=\"password\" name=\"password\" type=\"password\" maxlength=\"64\" autocomplete=\"new-password\" placeholder=\"")
                .append(editing ? "留空表示不修改密码" : "8-64位，含字母和数字").append("\">")
                .append("<p class=\"hint\">")
                .append(editing ? "留空表示不修改密码；如需重置，请输入8-64位且同时包含字母和数字的新密码。"
                        : "8-64位，且同时包含字母和数字。")
                .append("密码不会在页面中回显。</p>")
                .append(Html.fieldError(errors, "password")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"name\">医生姓名 <span class=\"req\">*</span></label>")
                .append("<input id=\"name\" name=\"name\" type=\"text\" value=\"").append(Html.value(values, "name"))
                .append("\" required maxlength=\"30\" placeholder=\"请输入真实姓名（演示请用虚构姓名）\">")
                .append(Html.fieldError(errors, "name")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"gender\">性别 <span class=\"req\">*</span></label>")
                .append("<select id=\"gender\" name=\"gender\" required>")
                .append(Html.option("男", "男", raw(values, "gender")))
                .append(Html.option("女", "女", raw(values, "gender")))
                .append(Html.option("其他", "其他", raw(values, "gender")))
                .append("</select>").append(Html.fieldError(errors, "gender")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"title\">职称 <span class=\"req\">*</span></label>")
                .append("<input id=\"title\" name=\"title\" type=\"text\" value=\"").append(Html.value(values, "title"))
                .append("\" required maxlength=\"30\" placeholder=\"如 主治医师\">")
                .append(Html.fieldError(errors, "title")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"phone\">手机号 <span class=\"req\">*</span></label>")
                .append("<input id=\"phone\" name=\"phone\" type=\"tel\" value=\"").append(Html.value(values, "phone"))
                .append("\" required maxlength=\"11\" inputmode=\"numeric\" placeholder=\"11位手机号\">")
                .append(Html.fieldError(errors, "phone")).append("</div>\n")
                .append("<div class=\"field full\"><label for=\"specialty\">专长/科室 <span class=\"req\">*</span></label>")
                .append("<input id=\"specialty\" name=\"specialty\" type=\"text\" value=\"").append(Html.value(values, "specialty"))
                .append("\" required maxlength=\"50\" placeholder=\"如 全科、内科、儿科\">")
                .append(Html.fieldError(errors, "specialty")).append("</div>\n")
                .append("</div>\n<div class=\"form-actions\">")
                .append("<button type=\"submit\" class=\"btn btn-primary\">保存医生信息</button>")
                .append("<a class=\"btn btn-ghost\" href=\"").append(cancelHref).append("\">取消</a>")
                .append("</div>\n</form>\n</section>\n");
        return Html.page(ctx, editing ? "编辑医生" : "新增医生", "/admin/doctors", sb.toString());
    }

    static String medicinesPage(RequestContext ctx, List<Medicine> medicines, String q) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<div class=\"page-head\"><div><h1>药品管理</h1>")
                .append("<p class=\"muted\">维护诊所药品目录、库存与价格，仅供管理员操作。</p></div>")
                .append("<a class=\"btn btn-primary\" href=\"/admin/medicines/new\">+ 新增药品</a></div>\n")
                .append("<div class=\"panel\">\n")
                .append("<form class=\"search-form\" method=\"get\" action=\"/admin/medicines\">")
                .append("<label class=\"sr-only\" for=\"medicine-search\">检索药品</label>")
                .append("<input id=\"medicine-search\" type=\"search\" name=\"q\" value=\"").append(Html.escape(q))
                .append("\" maxlength=\"100\" placeholder=\"按名称、类别、规格或厂家检索\">")
                .append("<button class=\"btn\" type=\"submit\">查询</button>");
        if (q != null && !q.isEmpty()) {
            sb.append("<a class=\"btn btn-ghost\" href=\"/admin/medicines\">清空</a>");
        }
        sb.append("</form>\n<div class=\"result-hint\">共 ").append(medicines.size()).append(" 种药品");
        if (q != null && !q.isEmpty()) {
            sb.append("（关键词：").append(Html.escape(q)).append("）");
        }
        sb.append("</div>\n");
        if (medicines.isEmpty()) {
            sb.append("<div class=\"empty-state\"><strong>没有找到符合条件的药品</strong>")
                    .append("<p>可以调整检索关键词，或新增一种药品。</p>")
                    .append("<a class=\"btn btn-primary\" href=\"/admin/medicines/new\">+ 新增药品</a></div>\n");
        } else {
            sb.append("<div class=\"table-wrap\"><table>\n")
                    .append("<caption class=\"sr-only\">药品列表</caption><thead><tr>")
                    .append("<th scope=\"col\">药品名称</th><th scope=\"col\">类别</th><th scope=\"col\">规格</th>")
                    .append("<th scope=\"col\">单位</th><th scope=\"col\" class=\"num\">库存</th>")
                    .append("<th scope=\"col\" class=\"num\">价格</th><th scope=\"col\">生产厂家</th>")
                    .append("<th scope=\"col\">操作</th></tr></thead><tbody>\n");
            for (Medicine m : medicines) {
                String confirmDelete = "确定删除药品“" + m.name + "（" + m.specification + "）”吗？删除后不可恢复。";
                sb.append("<tr>")
                        .append("<td data-label=\"药品名称\"><strong>").append(Html.escape(m.name)).append("</strong></td>")
                        .append("<td data-label=\"类别\">").append(Html.escape(m.category)).append("</td>")
                        .append("<td data-label=\"规格\">").append(Html.escape(m.specification)).append("</td>")
                        .append("<td data-label=\"单位\">").append(Html.escape(m.unit)).append("</td>")
                        .append("<td data-label=\"库存\" class=\"num\">").append(m.stock).append("</td>")
                        .append("<td data-label=\"价格\" class=\"num\">").append(Html.escape(m.priceDisplay())).append("</td>")
                        .append("<td data-label=\"生产厂家\">").append(Html.escape(m.manufacturer.isEmpty() ? "—" : m.manufacturer)).append("</td>")
                        .append("<td data-label=\"操作\"><div class=\"actions\">")
                        .append("<a class=\"btn btn-sm\" href=\"/admin/medicines/").append(m.id).append("/edit\">编辑</a>")
                        .append("<form method=\"post\" action=\"/admin/medicines/").append(m.id)
                        .append("/delete\" class=\"inline-form\" data-confirm=\"").append(Html.escape(confirmDelete))
                        .append("\">").append(Html.csrfField(ctx))
                        .append("<button type=\"submit\" class=\"btn btn-sm btn-danger\">删除</button></form>")
                        .append("</div></td></tr>\n");
            }
            sb.append("</tbody></table></div>\n");
        }
        sb.append("</div>\n");
        return Html.page(ctx, "药品管理", "/admin/medicines", sb.toString());
    }

    static String medicineFormPage(RequestContext ctx, boolean editing, int medicineId,
                                   Map<String, String> values, Map<String, String> errors) {
        String formAction = editing ? "/admin/medicines/" + medicineId + "/edit" : "/admin/medicines/new";
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<div class=\"page-head\"><div><h1>").append(editing ? "编辑药品" : "新增药品").append("</h1>")
                .append("<p class=\"muted\">带 <span class=\"req\">*</span> 的为必填项；价格最多保留两位小数。</p>")
                .append("</div><a class=\"btn btn-ghost\" href=\"/admin/medicines\">返回列表</a></div>\n")
                .append("<section class=\"panel form-card\">\n")
                .append(Html.errorSummary(errors))
                .append("<form method=\"post\" action=\"").append(formAction).append("\" class=\"stack\" autocomplete=\"off\">\n")
                .append(Html.csrfField(ctx))
                .append("<div class=\"form-grid\">\n")
                .append("<div class=\"field\"><label for=\"name\">药品名称 <span class=\"req\">*</span></label>")
                .append("<input id=\"name\" name=\"name\" type=\"text\" value=\"").append(Html.value(values, "name"))
                .append("\" required maxlength=\"80\" placeholder=\"如 阿莫西林胶囊\">")
                .append(Html.fieldError(errors, "name")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"category\">类别 <span class=\"req\">*</span></label>")
                .append("<input id=\"category\" name=\"category\" type=\"text\" value=\"").append(Html.value(values, "category"))
                .append("\" required maxlength=\"40\" placeholder=\"如 抗生素、解热镇痛\">")
                .append(Html.fieldError(errors, "category")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"specification\">规格 <span class=\"req\">*</span></label>")
                .append("<input id=\"specification\" name=\"specification\" type=\"text\" value=\"")
                .append(Html.value(values, "specification")).append("\" required maxlength=\"60\" placeholder=\"如 0.25g*24粒\">")
                .append("<p class=\"hint\">同名同规格的药品不能重复录入。</p>")
                .append(Html.fieldError(errors, "specification")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"unit\">单位 <span class=\"req\">*</span></label>")
                .append("<input id=\"unit\" name=\"unit\" type=\"text\" value=\"").append(Html.value(values, "unit"))
                .append("\" required maxlength=\"10\" placeholder=\"如 盒、瓶、袋\">")
                .append(Html.fieldError(errors, "unit")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"stock\">库存数量 <span class=\"req\">*</span></label>")
                .append("<input id=\"stock\" name=\"stock\" type=\"number\" min=\"0\" max=\"999999\" step=\"1\" value=\"")
                .append(Html.value(values, "stock")).append("\" required placeholder=\"0-999999 的整数\">")
                .append(Html.fieldError(errors, "stock")).append("</div>\n")
                .append("<div class=\"field\"><label for=\"price\">价格（元） <span class=\"req\">*</span></label>")
                .append("<input id=\"price\" name=\"price\" type=\"text\" inputmode=\"decimal\" value=\"")
                .append(Html.value(values, "price")).append("\" required maxlength=\"9\" placeholder=\"如 18.50\">")
                .append("<p class=\"hint\">范围 0-99999.99，最多两位小数。</p>")
                .append(Html.fieldError(errors, "price")).append("</div>\n")
                .append("<div class=\"field full\"><label for=\"manufacturer\">生产厂家</label>")
                .append("<input id=\"manufacturer\" name=\"manufacturer\" type=\"text\" value=\"")
                .append(Html.value(values, "manufacturer")).append("\" maxlength=\"100\" placeholder=\"选填，如 安宁制药\">")
                .append(Html.fieldError(errors, "manufacturer")).append("</div>\n")
                .append("</div>\n<div class=\"form-actions\">")
                .append("<button type=\"submit\" class=\"btn btn-primary\">保存药品信息</button>")
                .append("<a class=\"btn btn-ghost\" href=\"/admin/medicines\">取消</a>")
                .append("</div>\n</form>\n</section>\n");
        return Html.page(ctx, editing ? "编辑药品" : "新增药品", "/admin/medicines", sb.toString());
    }

    private static String raw(Map<String, String> values, String key) {
        if (values == null) {
            return "";
        }
        String value = values.get(key);
        return value == null ? "" : value;
    }
}
