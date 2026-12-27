package com.resumecoach.modules.interview.mapper;

import com.resumecoach.modules.interview.entity.InterviewMessage;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface InterviewMessageMapper {

    String COLUMNS = "id, session_id, role, content, round_no, created_at";

    @Insert("INSERT INTO interview_messages (session_id, role, content, round_no) " +
            "SELECT id, #{role}, #{content}, #{roundNo} FROM interview_sessions " +
            "WHERE id = #{sessionId} AND user_id = #{userId}")
    int insertForOwnedSession(@Param("sessionId") Long sessionId, @Param("userId") Long userId,
                              @Param("role") String role, @Param("content") String content, @Param("roundNo") int roundNo);

    @Select("SELECT " + COLUMNS + " FROM interview_messages WHERE session_id = #{sessionId} " +
            "AND session_id IN (SELECT id FROM interview_sessions WHERE id = #{sessionId} AND user_id = #{userId}) " +
            "ORDER BY id DESC LIMIT #{limit}")
    List<InterviewMessage> findRecentBySessionId(@Param("sessionId") Long sessionId,
                                                 @Param("userId") Long userId,
                                                 @Param("limit") int limit);

    @Select("SELECT " + COLUMNS + " FROM interview_messages WHERE session_id = #{sessionId} " +
            "AND session_id IN (SELECT id FROM interview_sessions WHERE id = #{sessionId} AND user_id = #{userId}) " +
            "ORDER BY id ASC")
    List<InterviewMessage> findBySessionId(@Param("sessionId") Long sessionId, @Param("userId") Long userId);

    @Delete("DELETE FROM interview_messages WHERE session_id = #{sessionId} " +
            "AND session_id IN (SELECT id FROM interview_sessions WHERE id = #{sessionId} AND user_id = #{userId})")
    int deleteBySessionIdAndUserId(@Param("sessionId") Long sessionId, @Param("userId") Long userId);
}
