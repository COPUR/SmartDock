package org.dromara.system.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.util.ObjectUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletResponse;
import lombok.AllArgsConstructor;
import org.dromara.common.core.constant.CacheNames;
import org.dromara.common.core.domain.dto.OssDTO;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.service.OssService;
import org.dromara.common.core.utils.DateUtils;
import org.dromara.common.core.utils.MapstructUtils;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.common.core.utils.StreamUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.core.utils.file.FileUtils;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.oss.address.AddressMigrationState;
import org.dromara.common.oss.address.OssAddressNormalizer;
import org.dromara.common.oss.entity.UploadResult;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.factory.OssFactory;
import org.dromara.common.oss.port.ObjectRef;
import org.dromara.common.oss.port.ObjectStoragePort;
import org.dromara.common.oss.port.ObjectStream;
import org.dromara.common.oss.port.PutObjectCommand;
import org.dromara.common.oss.port.StoredObject;
import org.dromara.common.oss.profile.StorageBindingRegistry;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.system.domain.SysOss;
import org.dromara.system.domain.SysOssExt;
import org.dromara.system.domain.bo.SysOssBo;
import org.dromara.system.domain.vo.SysOssVo;
import org.dromara.system.event.OssFileUploadedEvent;
import org.dromara.system.mapper.SysOssMapper;
import org.dromara.system.service.FileGuardChecker;
import org.dromara.system.service.FileReviewGate;
import org.dromara.system.service.ISysOssService;
import org.dromara.system.service.StorageWriteFreezeGuard;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 文件上传 服务层实现
 *
 * @author Lion Li
 */
@AllArgsConstructor
@Service
public class SysOssServiceImpl implements ISysOssService, OssService {

    private static final int LEGACY_SERVICE_MAX_LEN = 20;

    private final SysOssMapper baseMapper;

    /** 编程式事务：OSS HTTP 上传留在事务外，sys_oss 插入与审核建单收进同一短事务（合同#1） */
    private final TransactionTemplate transactionTemplate;

    /** 同步事件发布器：事务内发布 OssFileUploadedEvent，dcs 监听器同事务建审核单 */
    private final ApplicationEventPublisher eventPublisher;

    /** 文件审核闸门（实现方在 ruoyi-mission；可空注入，dcs 未装配时按无审核直通，合同#5） */
    private final ObjectProvider<FileReviewGate> fileReviewGateProvider;

    /** 文件安全检测器（file-guard 批二；实现方在 ruoyi-mission，可空注入=未装配时上传零变化） */
    private final ObjectProvider<FileGuardChecker> fileGuardCheckerProvider;

    /** 对象存储迁移维护写冻结守卫（SMD-49；可空注入=旧单测或未配置时默认可写） */
    private final ObjectProvider<StorageWriteFreezeGuard> storageWriteFreezeGuardProvider;

    /** 多桶/多用途 Profile 绑定注册表（SMD-51；显式装配时优先按 bizSource 路由到对应后端，未配置时回落 OssFactory） */
    private final ObjectProvider<StorageBindingRegistry> storageBindingRegistryProvider;

    /** 地址无关 URL 解析器（SMD-53；供 URL 搜索过滤将完整 URL 解析为 storage_profile + object_key） */
    private final ObjectProvider<OssAddressNormalizer> addressNormalizerProvider;

    public SysOssServiceImpl(
        SysOssMapper baseMapper,
        TransactionTemplate transactionTemplate,
        ApplicationEventPublisher eventPublisher,
        ObjectProvider<FileReviewGate> fileReviewGateProvider,
        ObjectProvider<FileGuardChecker> fileGuardCheckerProvider,
        ObjectProvider<StorageWriteFreezeGuard> storageWriteFreezeGuardProvider
    ) {
        this(
            baseMapper,
            transactionTemplate,
            eventPublisher,
            fileReviewGateProvider,
            fileGuardCheckerProvider,
            storageWriteFreezeGuardProvider,
            null,
            null
        );
    }

    public SysOssServiceImpl(
        SysOssMapper baseMapper,
        TransactionTemplate transactionTemplate,
        ApplicationEventPublisher eventPublisher,
        ObjectProvider<FileReviewGate> fileReviewGateProvider,
        ObjectProvider<FileGuardChecker> fileGuardCheckerProvider,
        ObjectProvider<StorageWriteFreezeGuard> storageWriteFreezeGuardProvider,
        ObjectProvider<StorageBindingRegistry> storageBindingRegistryProvider
    ) {
        this(
            baseMapper,
            transactionTemplate,
            eventPublisher,
            fileReviewGateProvider,
            fileGuardCheckerProvider,
            storageWriteFreezeGuardProvider,
            storageBindingRegistryProvider,
            null
        );
    }

    @Override
    public TableDataInfo<SysOssVo> queryPageList(SysOssBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<SysOss> lqw = buildQueryWrapper(bo);
        Page<SysOssVo> result = baseMapper.selectVoPage(pageQuery.build(), lqw);
        List<SysOssVo> filterResult = StreamUtils.toList(result.getRecords(), this::matchingUrl);
        applyReviewMask(filterResult);
        result.setRecords(filterResult);
        return TableDataInfo.build(result);
    }

    @Override
    public List<SysOssVo> listByIds(Collection<Long> ossIds) {
        List<SysOssVo> list = new ArrayList<>();
        SysOssServiceImpl ossService = SpringUtils.getAopProxy(this);
        for (Long id : ossIds) {
            SysOssVo vo = ossService.getById(id);
            if (ObjectUtil.isNotNull(vo)) {
                try {
                    list.add(this.matchingUrl(vo));
                } catch (Exception ignored) {
                    list.add(vo);
                }
            }
        }
        applyReviewMask(list);
        return list;
    }

    private void applyReviewMask(List<SysOssVo> list) {
        FileReviewGate gate = fileReviewGateProvider.getIfAvailable();
        if (gate == null || list.isEmpty()) {
            return;
        }
        List<Long> idList = list.stream().map(SysOssVo::getOssId).toList();
        Map<Long, FileReviewGate.ReviewBlock> blocked = gate.blockedInfoMap(idList);
        for (int i = 0; i < list.size(); i++) {
            SysOssVo vo = list.get(i);
            FileReviewGate.ReviewBlock b = blocked.get(vo.getOssId());
            if (b != null) {
                list.set(i, buildReviewPlaceholder(vo, b));
            }
        }
        Map<Long, FileReviewGate.ReviewBlock> owned = gate.uploaderStatusMap(idList);
        for (int i = 0; i < list.size(); i++) {
            SysOssVo vo = list.get(i);
            FileReviewGate.ReviewBlock b = owned.get(vo.getOssId());
            if (b != null && vo.getReviewStatus() == null) {
                SysOssVo marked = buildReviewPlaceholder(vo, b);
                marked.setUrl(vo.getUrl());
                list.set(i, marked);
            }
        }
    }

    private SysOssVo buildReviewPlaceholder(SysOssVo vo, FileReviewGate.ReviewBlock b) {
        SysOssVo placeholder = new SysOssVo();
        placeholder.setOssId(vo.getOssId());
        placeholder.setFileName(vo.getFileName());
        placeholder.setOriginalName(vo.getOriginalName());
        placeholder.setFileSuffix(vo.getFileSuffix());
        placeholder.setService(vo.getService());
        placeholder.setStorageProfile(vo.getStorageProfile());
        placeholder.setObjectKey(vo.getObjectKey());
        placeholder.setAddressState(vo.getAddressState());
        placeholder.setCreateTime(vo.getCreateTime());
        placeholder.setCreateBy(vo.getCreateBy());
        placeholder.setCreateByName(vo.getCreateByName());
        placeholder.setUrl("");
        placeholder.setReviewStatus(b.status());
        placeholder.setRejectReason(b.reason());
        return placeholder;
    }

    @Override
    public String selectUrlByIds(String ossIds) {
        List<String> list = new ArrayList<>();
        SysOssServiceImpl ossService = SpringUtils.getAopProxy(this);
        for (Long id : StringUtils.splitTo(ossIds, Convert::toLong)) {
            SysOssVo vo = ossService.getById(id);
            if (ObjectUtil.isNotNull(vo)) {
                try {
                    list.add(this.matchingUrl(vo).getUrl());
                } catch (Exception ignored) {
                    list.add(vo.getUrl());
                }
            }
        }
        return StringUtils.joinComma(list);
    }

    @Override
    public List<OssDTO> selectByIds(String ossIds) {
        List<OssDTO> list = new ArrayList<>();
        for (Long id : StringUtils.splitTo(ossIds, Convert::toLong)) {
            SysOssVo vo = SpringUtils.getAopProxy(this).getById(id);
            if (ObjectUtil.isNotNull(vo)) {
                try {
                    vo.setUrl(this.matchingUrl(vo).getUrl());
                    list.add(BeanUtil.toBean(vo, OssDTO.class));
                } catch (Exception ignored) {
                    list.add(BeanUtil.toBean(vo, OssDTO.class));
                }
            }
        }
        return list;
    }

    LambdaQueryWrapper<SysOss> buildQueryWrapper(SysOssBo bo) {
        Map<String, Object> params = bo.getParams();
        Date beginCreateTime = DateUtils.parseDate(params.get("beginCreateTime"));
        Date endCreateTime = DateUtils.parseDate(params.get("endCreateTime"));
        LambdaQueryWrapper<SysOss> lqw = Wrappers.lambdaQuery();
        lqw.like(StringUtils.isNotBlank(bo.getFileName()), SysOss::getFileName, bo.getFileName());
        lqw.like(StringUtils.isNotBlank(bo.getOriginalName()), SysOss::getOriginalName, bo.getOriginalName());
        lqw.eq(StringUtils.isNotBlank(bo.getFileSuffix()), SysOss::getFileSuffix, bo.getFileSuffix());

        // SMD-53 (v_sketch §12.3): URL search/filtering resolves incoming URLs to canonical storage_profile + object_key
        if (StringUtils.isNotBlank(bo.getUrl())) {
            Optional<ObjectRef> resolvedRef = tryResolveSearchUrl(bo.getUrl(), bo.getService());
            if (resolvedRef.isPresent()) {
                ObjectRef ref = resolvedRef.get();
                lqw.and(w -> w
                    .and(inner -> inner.eq(SysOss::getStorageProfile, ref.profile()).eq(SysOss::getObjectKey, ref.key()))
                    .or()
                    .eq(SysOss::getUrl, bo.getUrl())
                );
            } else {
                lqw.eq(SysOss::getUrl, bo.getUrl());
            }
        }

        lqw.eq(StringUtils.isNotBlank(bo.getStorageProfile()), SysOss::getStorageProfile, bo.getStorageProfile());
        lqw.eq(StringUtils.isNotBlank(bo.getObjectKey()), SysOss::getObjectKey, bo.getObjectKey());
        lqw.between(beginCreateTime != null && endCreateTime != null,
            SysOss::getCreateTime, beginCreateTime, endCreateTime);
        lqw.eq(ObjectUtil.isNotNull(bo.getCreateBy()), SysOss::getCreateBy, bo.getCreateBy());
        lqw.eq(StringUtils.isNotBlank(bo.getService()), SysOss::getService, bo.getService());
        lqw.orderByAsc(SysOss::getOssId);
        return lqw;
    }

    private Optional<ObjectRef> tryResolveSearchUrl(String rawUrl, String serviceHint) {
        if (addressNormalizerProvider == null) {
            return Optional.empty();
        }
        OssAddressNormalizer normalizer = addressNormalizerProvider.getIfAvailable();
        if (normalizer == null) {
            return Optional.empty();
        }
        return normalizer.tryResolveUrl(rawUrl, serviceHint);
    }

    @Cacheable(cacheNames = CacheNames.SYS_OSS, key = "#ossId")
    @Override
    public SysOssVo getById(Long ossId) {
        return baseMapper.selectVoById(ossId);
    }

    @CacheEvict(cacheNames = CacheNames.SYS_OSS, key = "#ossId")
    @Override
    public boolean updateOriginalName(Long ossId, String originalName) {
        if (ossId == null || originalName == null || originalName.isBlank()) {
            return false;
        }
        return baseMapper.update(null,
            Wrappers.<SysOss>lambdaUpdate()
                .set(SysOss::getOriginalName, originalName)
                .eq(SysOss::getOssId, ossId)) > 0;
    }

    @Override
    public void download(Long ossId, HttpServletResponse response) throws IOException {
        checkReviewVisible(ossId);
        SysOssVo sysOss = SpringUtils.getAopProxy(this).getById(ossId);
        if (ObjectUtil.isNull(sysOss)) {
            throw new ServiceException("文件数据不存在!");
        }
        ObjectRef ref = resolveCanonicalObjectRefForRead(sysOss);
        FileUtils.setAttachmentResponseHeader(response, sysOss.getOriginalName());
        response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE + "; charset=UTF-8");
        ObjectStoragePort storage = resolvePortForService(ref.profile());
        try (ObjectStream stream = storage.get(ref)) {
            if (stream.contentLength() >= 0) {
                response.setContentLengthLong(stream.contentLength());
            }
            stream.writeTo(response.getOutputStream());
        }
    }

    @Override
    public void preview(Long ossId, HttpServletResponse response) throws IOException {
        checkReviewVisible(ossId);
        SysOssVo sysOss = SpringUtils.getAopProxy(this).getById(ossId);
        if (ObjectUtil.isNull(sysOss)) {
            throw new ServiceException("文件数据不存在!");
        }
        ObjectRef ref = resolveCanonicalObjectRefForRead(sysOss);
        String contentType = null;
        SysOssExt ext = parseExt(sysOss.getExt1());
        if (ext != null && StringUtils.isNotBlank(ext.getContentType())) {
            contentType = ext.getContentType();
        }
        if (StringUtils.isBlank(contentType)) {
            contentType = FileUtils.getMimeType(sysOss.getFileSuffix());
        }
        response.setContentType(contentType);
        ObjectStoragePort storage = resolvePortForService(ref.profile());
        try (ObjectStream stream = storage.get(ref)) {
            if (stream.contentLength() >= 0) {
                response.setContentLengthLong(stream.contentLength());
            }
            stream.writeTo(response.getOutputStream());
        }
    }

    private SysOssExt parseExt(String ext1) {
        if (StringUtils.isBlank(ext1)) {
            return null;
        }
        try {
            return JsonUtils.parseObject(ext1, SysOssExt.class);
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public SysOssVo upload(MultipartFile file) {
        return upload(file, "OTHER", null);
    }

    @Override
    public SysOssVo upload(MultipartFile file, String bizSource, Long missionId) {
        assertStorageWritable("upload");
        if (ObjectUtil.isNull(file) || file.isEmpty()) {
            throw new ServiceException("上传文件不能为空");
        }
        FileGuardChecker guard = fileGuardCheckerProvider.getIfAvailable();
        String guardRisk = guard != null ? guard.checkUpload(file) : null;
        String originalfileName = file.getOriginalFilename();
        String suffix = StringUtils.substring(originalfileName, originalfileName.lastIndexOf("."), originalfileName.length());
        ObjectStoragePort storage = resolvePortForBizSource(bizSource);
        String objectKey = storage.generateKey(suffix);
        ObjectRef objectRef = ObjectRef.of(storage.profileName(), objectKey);
        UploadResult uploadResult;
        try {
            StoredObject stored = storage.put(PutObjectCommand.fromBytes(objectRef, file.getBytes(), file.getContentType()));
            uploadResult = UploadResult.builder()
                .url(stored.url())
                .filename(stored.ref().key())
                .eTag(stored.eTag())
                .build();
        } catch (IOException e) {
            throw new ServiceException(e.getMessage());
        }
        SysOssExt ext1 = new SysOssExt();
        ext1.setFileSize(file.getSize());
        ext1.setContentType(file.getContentType());
        OssFileUploadedEvent event = new OssFileUploadedEvent(originalfileName, suffix, file.getContentType(),
            file.getSize(), bizSource, missionId, LoginHelper.getUserId());
        if (guardRisk != null) {
            event.setGuardReason(guardRisk);
        }
        SysOssVo vo;
        try {
            vo = transactionTemplate.execute(st -> {
                SysOssVo v = buildResultEntity(originalfileName, suffix, storage.profileName(), uploadResult, ext1);
                event.setOssId(v.getOssId());
                eventPublisher.publishEvent(event);
                return v;
            });
        } catch (Exception e) {
            storage.delete(objectRef);
            throw e;
        }
        String reviewStatus = StringUtils.isBlank(event.getReviewStatus()) ? "SKIPPED" : event.getReviewStatus();
        vo.setReviewStatus(reviewStatus);
        return vo;
    }

    @Override
    public SysOssVo upload(File file) {
        assertStorageWritable("upload");
        if (ObjectUtil.isNull(file) || !file.isFile() || file.length() <= 0) {
            throw new ServiceException("上传文件不能为空");
        }
        String originalfileName = file.getName();
        String suffix = StringUtils.substring(originalfileName, originalfileName.lastIndexOf("."), originalfileName.length());
        ObjectStoragePort storage = resolvePortForBizSource("OTHER");
        long length = file.length();
        String objectKey = storage.generateKey(suffix);
        ObjectRef objectRef = ObjectRef.of(storage.profileName(), objectKey);
        StoredObject stored;
        try {
            stored = storage.put(PutObjectCommand.fromFile(objectRef, file.toPath(), FileUtils.getMimeType(suffix), null));
        } finally {
            FileUtils.del(file.toPath());
        }
        UploadResult uploadResult = UploadResult.builder()
            .url(stored.url())
            .filename(stored.ref().key())
            .eTag(stored.eTag())
            .build();
        SysOssExt ext1 = new SysOssExt();
        ext1.setFileSize(length);
        return buildResultEntity(originalfileName, suffix, storage.profileName(), uploadResult, ext1);
    }

    @NotNull
    private SysOssVo buildResultEntity(
        String originalfileName,
        String suffix,
        String profileName,
        UploadResult uploadResult,
        SysOssExt ext1
    ) {
        SysOss oss = new SysOss();
        // Expand phase (v_sketch §12.3): write canonical storage_profile + object_key AND transitional compatibility columns
        oss.setStorageProfile(profileName);
        oss.setObjectKey(uploadResult.getFilename());
        oss.setAddressState(AddressMigrationState.MIGRATED.name());
        oss.setUrl(uploadResult.getUrl());
        oss.setFileSuffix(suffix);
        oss.setFileName(uploadResult.getFilename());
        oss.setOriginalName(originalfileName);
        oss.setService(truncateLegacyServiceAlias(profileName));
        oss.setExt1(JsonUtils.toJsonString(ext1));
        baseMapper.insert(oss);

        SysOssVo sysOssVo = MapstructUtils.convert(oss, SysOssVo.class);
        if (sysOssVo == null) {
            sysOssVo = new SysOssVo();
            sysOssVo.setOssId(oss.getOssId());
            sysOssVo.setFileName(oss.getFileName());
            sysOssVo.setOriginalName(oss.getOriginalName());
            sysOssVo.setFileSuffix(oss.getFileSuffix());
            sysOssVo.setUrl(oss.getUrl());
            sysOssVo.setExt1(oss.getExt1());
            sysOssVo.setService(oss.getService());
            sysOssVo.setStorageProfile(oss.getStorageProfile());
            sysOssVo.setObjectKey(oss.getObjectKey());
            sysOssVo.setAddressState(oss.getAddressState());
        }
        return this.matchingUrl(sysOssVo);
    }

    private static String truncateLegacyServiceAlias(String profileName) {
        if (profileName == null || profileName.isBlank()) {
            return "minio";
        }
        String trimmed = profileName.trim();
        return trimmed.length() <= LEGACY_SERVICE_MAX_LEN
            ? trimmed
            : trimmed.substring(0, LEGACY_SERVICE_MAX_LEN);
    }

    private void checkReviewVisible(Long ossId) {
        FileReviewGate gate = fileReviewGateProvider.getIfAvailable();
        if (gate != null && !gate.isVisibleToCurrentUser(ossId)) {
            throw new ServiceException("该文件正在审核或未通过审核，暂不可访问");
        }
    }

    private void assertStorageWritable(String operation) {
        if (storageWriteFreezeGuardProvider == null) {
            return;
        }
        StorageWriteFreezeGuard guard = storageWriteFreezeGuardProvider.getIfAvailable();
        if (guard != null) {
            guard.assertWritable(operation);
        }
    }

    /**
     * 删除OSS对象存储（SMD-53 / v_sketch §12.3 &amp; E9 / E24）：
     * 仅按规范 {@code ObjectRef(storageProfile, objectKey)}（或尚未迁移行的可信 {@code service + fileName}）删除，
     * 彻底移除从完整 {@code sys_oss.url} 剥离前缀猜 key 的脆弱逻辑；
     * 若记录处于 {@code QUARANTINED} 状态或缺少规范对象键，则拒绝删除直至人工修复，绝不误删或漏删。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Boolean deleteWithValidByIds(Collection<Long> ids, Boolean isValid) {
        assertStorageWritable("delete");
        List<SysOss> list = baseMapper.selectByIds(ids);
        for (SysOss sysOss : list) {
            if (AddressMigrationState.QUARANTINED.name().equalsIgnoreCase(sysOss.getAddressState())) {
                throw new ServiceException(
                    "E24: 对象记录(ossId=" + sysOss.getOssId() + ")处于地址隔离(QUARANTINED)状态，修复前拒绝删除"
                );
            }
            if (AddressMigrationState.EXTERNAL.name().equalsIgnoreCase(sysOss.getAddressState())) {
                // E25: 外部第三方链接不属于本系统对象存储，仅删除数据库引用记录，不向对象存储发删除请求
                continue;
            }
            ObjectRef ref = resolveCanonicalObjectRefForDelete(sysOss);
            ObjectStoragePort storage = resolvePortForService(ref.profile());
            storage.delete(ref);
        }
        FileReviewGate gate = fileReviewGateProvider.getIfAvailable();
        if (gate != null) {
            gate.onOssDeleted(new ArrayList<>(ids));
        }
        List<Long> evictIds = List.copyOf(ids);
        SysOssServiceImpl evictProxy = SpringUtils.getAopProxy(this);
        boolean deleted = baseMapper.deleteByIds(ids) > 0;
        if (deleted) {
            evictIds.forEach(evictProxy::evictOssCache);
        }
        return deleted;
    }

    private static ObjectRef resolveCanonicalObjectRefForDelete(SysOss sysOss) {
        String profile = StringUtils.isNotBlank(sysOss.getStorageProfile())
            ? sysOss.getStorageProfile().trim()
            : (StringUtils.isNotBlank(sysOss.getService()) ? sysOss.getService().trim() : null);
        String key = StringUtils.isNotBlank(sysOss.getObjectKey())
            ? sysOss.getObjectKey().trim()
            : (StringUtils.isNotBlank(sysOss.getFileName()) ? sysOss.getFileName().trim() : null);

        if (profile == null || key == null
            || key.startsWith("http://") || key.startsWith("https://")) {
            throw new ServiceException(
                "E9/E24: 对象记录(ossId=" + sysOss.getOssId()
                    + ")缺少规范 storage_profile / object_key，禁止从遗留完整 URL 猜测删除"
            );
        }
        return ObjectRef.of(profile, key);
    }

    private static ObjectRef resolveCanonicalObjectRefForRead(SysOssVo sysOss) {
        if (AddressMigrationState.QUARANTINED.name().equalsIgnoreCase(sysOss.getAddressState())) {
            throw new ServiceException("E24: 对象记录处于地址隔离状态，修复前暂不可读取");
        }
        if (AddressMigrationState.EXTERNAL.name().equalsIgnoreCase(sysOss.getAddressState())) {
            throw new ServiceException("E25: 外部 URL 记录不支持通过内部对象存储流直接下载");
        }
        String profile = StringUtils.isNotBlank(sysOss.getStorageProfile())
            ? sysOss.getStorageProfile().trim()
            : sysOss.getService();
        String key = StringUtils.isNotBlank(sysOss.getObjectKey())
            ? sysOss.getObjectKey().trim()
            : sysOss.getFileName();
        return ObjectRef.of(profile, key);
    }

    @CacheEvict(cacheNames = CacheNames.SYS_OSS, key = "#ossId")
    public void evictOssCache(Long ossId) {
    }

    /**
     * 读取时从活跃 Profile 动态生成返回 URL（v_sketch §12.3 / SMD-53）：
     * EXTERNAL 原样保留；QUARANTINED 不猜测动态地址；受管记录按 {@code ObjectRef(profile, key)}
     * 在公开桶生成活跃 Profile 公开地址、在私有或不支持匿名读桶生成 120 秒预签名 GET 地址。
     */
    SysOssVo matchingUrl(SysOssVo oss) {
        if (AddressMigrationState.EXTERNAL.name().equalsIgnoreCase(oss.getAddressState())
            || AddressMigrationState.QUARANTINED.name().equalsIgnoreCase(oss.getAddressState())) {
            return oss;
        }
        String profile = StringUtils.isNotBlank(oss.getStorageProfile())
            ? oss.getStorageProfile().trim()
            : oss.getService();
        String key = StringUtils.isNotBlank(oss.getObjectKey())
            ? oss.getObjectKey().trim()
            : oss.getFileName();
        if (StringUtils.isBlank(profile) || StringUtils.isBlank(key)) {
            return oss;
        }
        ObjectStoragePort storage = resolvePortForService(profile);
        ObjectRef ref = ObjectRef.of(profile, key);
        if (AccessPolicyType.PRIVATE == storage.accessPolicy() || !storage.capabilities().anonymousRead()) {
            oss.setUrl(storage.presignGet(ref, Duration.ofSeconds(120)).url());
        } else {
            oss.setUrl(storage.publicUrl(ref));
        }
        return oss;
    }

    private ObjectStoragePort resolvePortForBizSource(String bizSource) {
        if (storageBindingRegistryProvider != null) {
            StorageBindingRegistry bindingRegistry = storageBindingRegistryProvider.getIfAvailable();
            if (bindingRegistry != null) {
                String tenantId = StringUtils.blankToDefault(TenantHelper.getTenantId(), "000000");
                try {
                    return bindingRegistry.resolveForBizSource(tenantId, bizSource).port();
                } catch (Exception ignored) {
                    // 未配置显式 Profile 绑定时平滑回落 OssFactory 默认端口
                }
            }
        }
        return OssFactory.port();
    }

    private ObjectStoragePort resolvePortForService(String serviceOrProfile) {
        if (storageBindingRegistryProvider != null) {
            StorageBindingRegistry bindingRegistry = storageBindingRegistryProvider.getIfAvailable();
            if (bindingRegistry != null) {
                String tenantId = StringUtils.blankToDefault(TenantHelper.getTenantId(), "000000");
                try {
                    return bindingRegistry.resolvePortForProfileName(tenantId, serviceOrProfile);
                } catch (Exception ignored) {
                    try {
                        return bindingRegistry.resolve(tenantId, serviceOrProfile).port();
                    } catch (Exception ignoredToo) {
                        // 旧记录按 config_key 回落 OssFactory
                    }
                }
            }
        }
        return OssFactory.port(serviceOrProfile);
    }
}
