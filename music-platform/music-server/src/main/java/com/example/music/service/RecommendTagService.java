package com.example.music.service;

import com.example.music.dto.RecommendTagSaveDTO;
import com.example.music.entity.SongTag;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

public interface RecommendTagService {

    JsonNode vocab();

    List<SongTag> songTags(Long songId);

    List<SongTag> saveManualTags(Long songId, RecommendTagSaveDTO dto);
}
