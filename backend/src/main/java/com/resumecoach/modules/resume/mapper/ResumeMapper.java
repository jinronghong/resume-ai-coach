package com.resumecoach.modules.resume.mapper;

import com.resumecoach.modules.resume.entity.ResumeDocument;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface ResumeMapper {

    String COLUMNS = "id, user_id, file_name, file_hash, oss_url, parse_status, raw_text, structured_json, created_at";

    @Insert("INSERT INTO resume_documents (user_id, file_name, file_hash, oss_url, parse_status, raw_text) " +
            "VALUES (#{userId}, #{fileName}, #{fileHash}, #{ossUrl}, #{parseStatus}, #{rawText})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(ResumeDocument document);

    @Select("SELECT " + COLUMNS + " FROM resume_documents " +
            "WHERE user_id = #{userId} AND file_hash = #{fileHash} AND parse_status = 'SUCCESS' " +
            "AND deleted_at IS NULL ORDER BY id DESC LIMIT 1")
    ResumeDocument findSuccessByUserIdAndHash(@Param("userId") Long userId, @Param("fileHash") String fileHash);

    @Select("SELECT " + COLUMNS + " FROM resume_documents WHERE id = #{id} AND user_id = #{userId}")
    ResumeDocument findByIdAndUserId(@Param("id") Long id, @Param("userId") Long userId);

    @Select("SELECT " + COLUMNS + " FROM resume_documents WHERE id = #{id} AND user_id = #{userId} AND deleted_at IS NULL")
    ResumeDocument findActiveByIdAndUserId(@Param("id") Long id, @Param("userId") Long userId);

    @Select("SELECT " + COLUMNS + " FROM resume_documents WHERE user_id = #{userId} AND deleted_at IS NULL " +
            "ORDER BY created_at DESC, id DESC")
    List<ResumeDocument> findByUserId(@Param("userId") Long userId);

    @Update("UPDATE resume_documents SET deleted_at = NOW() WHERE id = #{id} AND user_id = #{userId} AND deleted_at IS NULL")
    int softDelete(@Param("id") Long id, @Param("userId") Long userId);

    @Select("SELECT id, file_name FROM resume_documents WHERE user_id = #{userId}")
    List<ResumeDocument> findFileNamesByUserId(@Param("userId") Long userId);

    @Update("UPDATE resume_documents SET parse_status = #{status} WHERE id = #{id} AND user_id = #{userId}")
    int updateStatus(@Param("id") Long id, @Param("userId") Long userId, @Param("status") String status);

    @Update("UPDATE resume_documents SET parse_status = 'SUCCESS', structured_json = #{structuredJson}::jsonb " +
            "WHERE id = #{id} AND user_id = #{userId}")
    int updateSuccess(@Param("id") Long id, @Param("userId") Long userId, @Param("structuredJson") String structuredJson);
}
