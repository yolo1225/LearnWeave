package com.example.learnweave.identity.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface LearnerLinkMapper {
    @Insert("""
            INSERT INTO identity_learner_link (user_id,learner_public_id)
            values (#{userId},#{learnerId})
            """)
    int insert(@Param("userId") Long userId,@Param("learnerId") String learnerId);

    @Select("SELECT learner_public_id FROM identity_learner_link WHERE user_id = #{userId}")
    String findLearnerIdByUserId(@Param("userId") Long userId);
}
