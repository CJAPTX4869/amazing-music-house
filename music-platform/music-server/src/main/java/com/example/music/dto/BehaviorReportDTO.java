package com.example.music.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 批量行为上报请求。一次最多 50 条；客户端断网时可重发，eventId 保证幂等。
 */
@Data
public class BehaviorReportDTO {

    @NotEmpty(message = "events 不能为空")
    @Size(max = 50, message = "一次最多上报 50 条行为")
    @Valid
    private List<BehaviorEventDTO> events;
}
