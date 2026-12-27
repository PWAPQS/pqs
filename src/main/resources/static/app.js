// 原生 JS：为删除、停用等敏感操作提供提交前确认。
// 确认文案由服务端写入表单的 data-confirm 属性。
(function () {
  "use strict";

  document.addEventListener("submit", function (event) {
    var form = event.target;
    if (!form || typeof form.getAttribute !== "function") {
      return;
    }
    var message = form.getAttribute("data-confirm");
    if (message && !window.confirm(message)) {
      event.preventDefault();
      event.stopPropagation();
    }
  });
})();
