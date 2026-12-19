package com.jitsimeet.api.service;

import com.jitsimeet.api.mapper.MeetingMapper;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MeetingMapperSqlContractTest {
    @Test
    void endingMeetingAlsoPersistsEndedAtTimestamp() throws Exception {
        var method = MeetingMapper.class.getMethod("updateStatusAuthorized", String.class, String.class, String.class, String.class);
        String sql = String.join(" ", method.getAnnotation(Update.class).value());
        assertTrue(sql.contains("ended_at"), "Ending a meeting must persist ended_at for post-meeting minutes access");
        assertTrue(sql.contains("CURRENT_TIMESTAMP"));
    }
}
