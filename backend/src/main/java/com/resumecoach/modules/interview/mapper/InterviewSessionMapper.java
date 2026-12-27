package com.resumecoach.modules.interview.mapper;

import com.resumecoach.modules.interview.entity.InterviewSession;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface InterviewSessionMapper {

    String COLUMNS = "id, user_id, resume_id, target_role, question_tree_json, history_summary, current_round, " +
            "max_rounds, status, summary_report, cost_credits, created_at";

    @Insert("INSERT INTO interview_sessions (user_id, resume_id, target_role, question_tree_json, current_round, " +
            "max_rounds, status, cost_credits) VALUES (#{userId}, #{resumeId}, #{targetRole}, " +
            "#{questionTreeJson}::jsonb, #{currentRound}, #{maxRounds}, #{status}, #{costCredits})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(InterviewSession session);

    @Select("SELECT " + COLUMNS + " FROM interview_sessions WHERE id = #{sessionId} AND user_id = #{userId}")
    InterviewSession findByIdAndUserId(@Param("sessionId") Long sessionId, @Param("userId") Long userId);

    @Select("SELECT " + COLUMNS + " FROM interview_sessions WHERE user_id = #{userId} ORDER BY created_at DESC, id DESC")
    List<InterviewSession> findByUserId(@Param("userId") Long userId);

    @Update("UPDATE interview_sessions SET current_round = #{nextRound} " +
            "WHERE id = #{sessionId} AND user_id = #{userId} AND status = 'ACTIVE' AND current_round = #{expectedRound}")
    int advanceRound(@Param("sessionId") Long sessionId, @Param("userId") Long userId,
                     @Param("nextRound") int nextRound, @Param("expectedRound") int expectedRound);

    @Update("UPDATE interview_sessions SET current_round = #{nextRound}, status = 'FINISHED', " +
            "summary_report = #{summaryReport}::jsonb " +
            "WHERE id = #{sessionId} AND user_id = #{userId} AND status = 'ACTIVE' AND current_round = #{expectedRound}")
    int finishWithReport(@Param("sessionId") Long sessionId, @Param("userId") Long userId,
                         @Param("nextRound") int nextRound, @Param("expectedRound") int expectedRound,
                         @Param("summaryReport") String summaryReport);

    @Update("UPDATE interview_sessions SET history_summary = #{summary} " +
            "WHERE id = #{sessionId} AND user_id = #{userId}")
    int updateHistorySummary(@Param("sessionId") Long sessionId, @Param("userId") Long userId, @Param("summary") String summary);

    @Update("UPDATE interview_sessions SET status = 'ABORTED' " +
            "WHERE id = #{sessionId} AND user_id = #{userId} AND status = 'ACTIVE'")
    int abortSession(@Param("sessionId") Long sessionId, @Param("userId") Long userId);

    @Update("UPDATE interview_sessions SET status = 'FINISHED', summary_report = #{summaryReport}::jsonb " +
            "WHERE id = #{sessionId} AND user_id = #{userId} AND status = 'ACTIVE'")
    int finishActiveWithReport(@Param("sessionId") Long sessionId, @Param("userId") Long userId,
                               @Param("summaryReport") String summaryReport);

    @Update("UPDATE interview_sessions SET summary_report = #{summaryReport}::jsonb " +
            "WHERE id = #{sessionId} AND user_id = #{userId} AND status = 'FINISHED'")
    int updateSummaryReport(@Param("sessionId") Long sessionId, @Param("userId") Long userId,
                            @Param("summaryReport") String summaryReport);

    @Delete("DELETE FROM interview_sessions WHERE id = #{sessionId} AND user_id = #{userId}")
    int deleteByIdAndUserId(@Param("sessionId") Long sessionId, @Param("userId") Long userId);
}
