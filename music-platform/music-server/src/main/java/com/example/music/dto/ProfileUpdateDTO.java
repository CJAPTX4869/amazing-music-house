package com.example.music.dto;

import lombok.Data;

import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PastOrPresent;

import java.time.LocalDate;

/**
 * 个人资料修改请求
 * <p>
 * 字段为 {@code null} 表示"不修改"；开放昵称 / 签名 / 地区 / 性别 / 生日。
 */
@Data
public class ProfileUpdateDTO {

    /** 昵称（null = 不修改） */
    @Size(max = 50, message = "昵称不能超过 50 个字符")
    private String nickname;

    /** 个性签名（null = 不修改；传空串表示清空） */
    @Size(max = 255, message = "个性签名不能超过 255 个字符")
    private String signature;

    /** 地区（null = 不修改；传空串表示清空；形如"吉林省 长春市"） */
    @Size(max = 100, message = "地区不能超过 100 个字符")
    private String region;

    /** 0=保密 1=男 2=女 */
    @Min(value = 0, message = "不支持的性别选项")
    @Max(value = 2, message = "不支持的性别选项")
    private Integer gender;

    @PastOrPresent(message = "生日不能晚于今天")
    private LocalDate birthday;

    /** true 时明确把生日置空（区别于 birthday=null 表示不修改） */
    private Boolean clearBirthday;

    /** 四个资料字段的公开开关；不传/null 表示不修改 */
    private Boolean genderVisible;
    private Boolean birthdayVisible;
    private Boolean regionVisible;
    private Boolean signatureVisible;
}
