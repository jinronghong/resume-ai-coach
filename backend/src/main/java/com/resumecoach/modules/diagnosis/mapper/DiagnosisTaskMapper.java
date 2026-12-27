package com.resumecoach.modules.diagnosis.mapper;

import com.resumecoach.modules.diagnosis.entity.DiagnosisTask;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface DiagnosisTaskMapper {

    String COLUMNS = "id, user_id, resume_id, target_role, jd_hash, jd_text, status, report_content, prompt_version, " +
            "model_used, tokens_in, tokens_out, cost_credits, created_at";

    @Insert("INSERT INTO diagnosis_tasks (user_id, resume_id, target_role, jd_hash, jd_text, status, prompt_version, " +
            "model_used, tokens_in, tokens_out, cost_credits) VALUES " +
            "(#{userId}, #{resumeId}, #{targetRole}, #{jdHash}, #{jdText}, #{status}, #{promptVersion}, " +
            "#{modelUsed}, #{tokensIn}, #{tokensOut}, #{costCredits})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(DiagnosisTask task);

    @Select("SELECT " + COLUMNS + " FROM diagnosis_tasks " +
            "WHERE resume_id = #{resumeId} AND target_role = #{targetRole} AND jd_hash = #{jdHash} AND status = 'SUCCESS' AND user_id = #{userId} " +
            "ORDER BY id DESC LIMIT 1")
    DiagnosisTask findCachedSuccess(@Param("resumeId") Long resumeId,
                                    @Param("targetRole") String targetRole,
                                    @Param("jdHash") String jdHash,
                                    @Param("userId") Long userId);

    @Select("SELECT " + COLUMNS + " FROM diagnosis_tasks WHERE id = #{taskId} AND user_id = #{userId}")
    DiagnosisTask findByIdAndUserId(@Param("taskId") Long taskId, @Param("userId") Long userId);

    @Select("SELECT " + COLUMNS + " FROM diagnosis_tasks " +
            "WHERE user_id = #{userId} AND (status IN ('SUCCESS', 'RUNNING') OR report_content IS NOT NULL) " +
            "ORDER BY created_at DESC, id DESC")
    List<DiagnosisTask> findByUserId(@Param("userId") Long userId);

    @Delete("DELETE FROM diagnosis_tasks WHERE id = #{taskId} AND user_id = #{userId} AND status = 'RUNNING'")
    int deleteRunningByIdAndUserId(@Param("taskId") Long taskId, @Param("userId") Long userId);

    @Update("UPDATE diagnosis_tasks SET status = 'SUCCESS', report_content = #{reportContent}, model_used = #{modelUsed} " +
            "WHERE id = #{taskId} AND user_id = #{userId} AND status = 'RUNNING'")
    int markSuccess(@Param("taskId") Long taskId, @Param("userId") Long userId,
                    @Param("reportContent") String reportContent, @Param("modelUsed") String modelUsed);

    @Update("UPDATE diagnosis_tasks SET status = 'FAILED' " +
            "WHERE id = #{taskId} AND user_id = #{userId} AND status = 'RUNNING'")
    int markFailed(@Param("taskId") Long taskId, @Param("userId") Long userId);

    @Select("SELECT " + COLUMNS + " FROM diagnosis_tasks " +
            "WHERE status = 'RUNNING' AND created_at < NOW() - INTERVAL '10 minutes' ORDER BY id LIMIT 200")
    List<DiagnosisTask> findTimeoutRunningTasks();
}
