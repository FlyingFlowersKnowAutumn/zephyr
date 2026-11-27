package com.example.blog.user.service;

import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.util.StreamUtils;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Locale;

/**
 * 验证码邮件发送。
 *
 * 邮件正文是 HTML（模板放在 resources/templates/email/verification-code.html），
 * 同时带一份纯文本正文作为兜底：拒绝显示 HTML 的客户端只会看到文本版。
 * 样式全部内联在模板里，因为 QQ 邮箱、Gmail、Outlook 都会丢掉 &lt;style&gt; 块和外链 CSS。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private static final String TEMPLATE_PATH = "templates/email/verification-code.html";
    private static final String SENDER_NAME = "微风日志";
    private static final String SITE_NAME = "Zéphyr · 微风日志";
    private static final int EXPIRE_MINUTES = 5;

    /** 验证码每一位渲染成一个圆角方格 */
    private static final String DIGIT_CELL =
            "<td width=\"48\" height=\"58\" align=\"center\" valign=\"middle\" "
            + "style=\"width:48px;height:58px;background-color:#f4f8fc;border:1px solid #dbe7f2;"
            + "border-radius:8px;font-family:'SF Mono',Consolas,Monaco,'Courier New',monospace;"
            + "font-size:30px;font-weight:700;color:#1b2733;line-height:58px;text-align:center;\">%s</td>";

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String senderEmail;

    /** 邮件里按钮和页脚用的站点地址 */
    @Value("${blog.base-url:https://zephyrlog.dpdns.org}")
    private String siteUrl;

    /** 模板只读一次，读进内存缓存；读取失败则降级为纯文本邮件 */
    private volatile String templateCache;

    /**
     * 同步发送：失败时会抛异常，由 VerificationCodeService 捕获并返回失败，
     * 避免之前 @Async 吞掉异常、调用方永远显示"发送成功"却收不到邮件。
     *
     * @param rawType 前端传来的验证码用途（REGISTER / FORGOT_PASSWORD ...），用于生成对应文案
     */
    public void sendVerificationCode(String toEmail, String code, String rawType) {
        String type = rawType == null ? "" : rawType.trim().toUpperCase(Locale.ROOT);
        String sceneDesc = sceneDescription(type);
        String plainText = buildPlainText(sceneDesc, code);

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(senderEmail, SENDER_NAME);
            helper.setTo(toEmail);
            helper.setSubject(subjectFor(type));

            String html = buildHtml(sceneDesc, code);
            if (html != null) {
                helper.setText(plainText, html);
            } else {
                helper.setText(plainText);
            }

            mailSender.send(message);
            log.info("Verification code mail sent to: {} (scene={})", toEmail, type.isEmpty() ? "UNKNOWN" : type);
        } catch (Exception e) {
            log.error("Failed to send verification code to: {}", toEmail, e);
            throw new RuntimeException("邮件发送失败", e);
        }
    }

    /** 按验证码用途给出文案，未知用途统一说"身份验证" */
    private String sceneDescription(String type) {
        return switch (type) {
            case "REGISTER" -> "您正在注册「" + SITE_NAME + "」账号";
            case "FORGOT_PASSWORD", "RESET_PASSWORD" -> "您正在重置「" + SITE_NAME + "」账号的登录密码";
            case "LOGIN", "PASSWORDLESS", "GUEST_LOGIN" -> "您正在登录「" + SITE_NAME + "」账号";
            default -> "您正在对「" + SITE_NAME + "」账号进行身份验证";
        };
    }

    private String subjectFor(String type) {
        return switch (type) {
            case "REGISTER" -> "【微风日志】注册验证码";
            case "FORGOT_PASSWORD", "RESET_PASSWORD" -> "【微风日志】重置密码验证码";
            case "LOGIN", "PASSWORDLESS", "GUEST_LOGIN" -> "【微风日志】登录验证码";
            default -> "【微风日志】验证码";
        };
    }

    private String buildPlainText(String sceneDesc, String code) {
        return sceneDesc + "，请在页面中输入以下验证码完成验证：\n\n"
                + "    " + code + "\n\n"
                + "验证码 " + EXPIRE_MINUTES + " 分钟内有效，请尽快使用。\n\n"
                + "若非本人操作，请直接忽略本邮件，您的账号不会受到任何影响。\n"
                + "为保障安全，请勿将此验证码告知他人。\n\n"
                + "—— " + SITE_NAME + "\n"
                + siteUrl + "\n\n"
                + "（此邮件由系统自动发送，请勿直接回复）";
    }

    /** 模板不可用时返回 null，调用方自动退回纯文本邮件 */
    private String buildHtml(String sceneDesc, String code) {
        String template = template();
        if (template == null) {
            return null;
        }
        return template
                .replace("{{PREHEADER}}", "您的验证码是 " + code + "，" + EXPIRE_MINUTES + " 分钟内有效。")
                .replace("{{SCENE_DESC}}", sceneDesc)
                .replace("{{CODE_CELLS}}", digitCells(code))
                .replace("{{EXPIRE_MINUTES}}", String.valueOf(EXPIRE_MINUTES))
                .replace("{{YEAR}}", String.valueOf(LocalDate.now().getYear()))
                .replace("{{SITE_URL}}", siteUrl)
                .replace("{{SITE_HOST}}", siteUrl.replaceFirst("^https?://", ""));
    }

    private String digitCells(String code) {
        StringBuilder sb = new StringBuilder(64);
        for (char c : code.toCharArray()) {
            sb.append(String.format(DIGIT_CELL, c));
        }
        return sb.toString();
    }

    private String template() {
        String cached = templateCache;
        if (cached != null) {
            return cached;
        }
        try (InputStream in = new ClassPathResource(TEMPLATE_PATH).getInputStream()) {
            cached = StreamUtils.copyToString(in, StandardCharsets.UTF_8);
            templateCache = cached;
            return cached;
        } catch (Exception e) {
            log.warn("验证码邮件模板 {} 读取失败，本次降级为纯文本邮件", TEMPLATE_PATH, e);
            return null;
        }
    }
}
