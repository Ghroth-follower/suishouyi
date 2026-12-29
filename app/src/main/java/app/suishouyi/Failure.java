package app.suishouyi;

/** Why a service gave no answer, in words for the person waiting for it. */
final class Failure extends Exception {
    enum Why {
        KEY("密钥不对，请到设置里检查"),
        DENIED("这个密钥没有权限"),
        BALANCE("余额不足，请充值或换一个服务"),
        LIMIT("请求太频繁或额度用完了，稍后再试"),
        MISSING("找不到这个模型或接口地址"),
        REFUSED("翻译服务没有接受这次请求"),
        LONG("内容太长，请分几句发"),
        SERVER("翻译服务暂时出错"),
        TIMEOUT("翻译服务没有及时回应"),
        NETWORK("连不上翻译服务，请检查手机网络"),
        ANSWER("翻译服务的回答不能用"),
        SETUP("翻译服务还没设置好");

        final String text;

        Why(String text) {
            this.text = text;
        }
    }

    final Why why;
    final int status;
    /** What the service said about it, or more about the setup. May be empty. */
    final String detail;

    Failure(Why why, int status, String detail) {
        super(why + " " + status + " " + detail);
        this.why = why;
        this.status = status;
        this.detail = detail;
    }

    Failure(Why why) {
        this(why, 0, "");
    }

    /** Whether asking elsewhere may help. A wrong key stays wrong. */
    boolean retryable() {
        return status == 0 ? why != Why.SETUP
                : status == 408 || status == 425 || status == 429 || status >= 500 && status < 600;
    }

    String text() {
        return why == Why.SETUP && !detail.isEmpty() ? detail : why.text;
    }

    /** With everything known, for the test in the settings. */
    String fullText() {
        String text = status == 0 ? text() : text() + "（" + status + "）";
        return why == Why.SETUP || detail.isEmpty() ? text : text + "\n" + detail;
    }
}
