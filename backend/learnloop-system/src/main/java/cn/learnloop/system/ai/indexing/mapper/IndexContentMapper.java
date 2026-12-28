package cn.learnloop.system.ai.indexing.mapper;

import cn.learnloop.system.ai.indexing.domain.entity.RagChunkEmbedding;
import cn.learnloop.system.ai.indexing.domain.entity.RagChunkSet;
import cn.learnloop.system.ai.indexing.domain.entity.RagDocumentChunk;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 分块集合、切片与 pgvector 向量存储 Mapper（不含任何检索 {@code <=>} 查询，检索由 E07 提供）。
 */
@Mapper
public interface IndexContentMapper {

    int insertChunkSet(RagChunkSet chunkSet);

    RagChunkSet selectChunkSetById(@Param("id") Long id);

    RagChunkSet selectReusableChunkSet(@Param("courseId") Long courseId,
                                       @Param("materialId") Long materialId,
                                       @Param("versionId") Long versionId,
                                       @Param("sha256") String sha256,
                                       @Param("parserVersion") String parserVersion,
                                       @Param("chunkingProfile") String chunkingProfile,
                                       @Param("embeddingInputVersion") String embeddingInputVersion);

    RagChunkSet selectLatestChunkSetByVersion(@Param("courseId") Long courseId,
                                              @Param("materialId") Long materialId,
                                              @Param("versionId") Long versionId);

    RagChunkSet selectActiveChunkSetByVersion(@Param("courseId") Long courseId,
                                              @Param("materialId") Long materialId,
                                              @Param("versionId") Long versionId);

    int insertChunks(@Param("chunks") List<RagDocumentChunk> chunks);

    List<RagDocumentChunk> selectChunksMissingEmbedding(@Param("chunkSetId") Long chunkSetId,
                                                        @Param("spaceId") Long spaceId);

    long countChunksBySetId(@Param("chunkSetId") Long chunkSetId);

    long countEmbeddingsBySetAndSpace(@Param("chunkSetId") Long chunkSetId,
                                      @Param("spaceId") Long spaceId);

    long countEmbeddingsByVersionAndSpace(@Param("courseId") Long courseId,
                                          @Param("materialId") Long materialId,
                                          @Param("versionId") Long versionId,
                                          @Param("spaceId") Long spaceId);

    int insertEmbeddings(@Param("rows") List<RagChunkEmbedding> rows);

    int deactivateChunkSetsByVersion(@Param("courseId") Long courseId,
                                     @Param("materialId") Long materialId,
                                     @Param("versionId") Long versionId,
                                     @Param("updater") String updater,
                                     @Param("now") LocalDateTime now);

    int activateChunkSet(@Param("id") Long id,
                         @Param("updater") String updater,
                         @Param("now") LocalDateTime now);

    int deleteChunkSetsByMaterial(@Param("courseId") Long courseId,
                                  @Param("materialId") Long materialId);

    int deleteChunkSetsExcluding(@Param("courseId") Long courseId,
                                 @Param("materialId") Long materialId,
                                 @Param("versionId") Long versionId,
                                 @Param("keepChunkSetId") Long keepChunkSetId);
}
