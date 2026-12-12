package com.life.bank.palm.web.controller.rail;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.common.result.CommonResponse;
import com.life.bank.palm.dao.rail.RailResource;
import com.life.bank.palm.dao.rail.RailTrainingMapper;
import com.life.bank.palm.service.rail.RailTrainingAccess;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import com.life.bank.palm.web.anotations.LoginRequired;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@Profile("railway")
@RequiredArgsConstructor
@RequestMapping("/rail/projects/{project}/sections/{section}/training/resources")
public class RailResourceController {
    private final RailTrainingAccess access;
    private final RailTrainingMapper mapper;

    @LoginRequired @GetMapping
    public CommonResponse<List<RailResource>> list(@PathVariable int project,@PathVariable int section,
                                                    @RequestParam(required=false) String visibility) {
        access.scope(RequestContextUtil.getCurrentUserId(),project,section);
        return CommonResponse.buildSuccess(mapper.resources(project,visibility));
    }

    @LoginRequired @PostMapping
    public CommonResponse<Boolean> upload(@PathVariable int project,@PathVariable int section,@RequestParam String visibility,
                                          @RequestParam MultipartFile file) throws IOException {
        int actor = RequestContextUtil.getCurrentUserId();
        access.admin(actor,project,section,false);
        if (!("PUBLIC".equals(visibility) || "PROJECT".equals(visibility))) throw new CommonBizException("资料可见范围无效");
        if (file.isEmpty() || file.getSize() > 8L*1024*1024) throw new CommonBizException("每份资料须在 8 MiB 以内");
        String name = file.getOriginalFilename();
        if (name == null || name.isEmpty() || name.length() > 180 || name.contains("/") || name.contains("\\")
                || name.chars().anyMatch(Character::isISOControl)) throw new CommonBizException("资料名称无效");
        byte[] bytes = file.getBytes();
        RailResource resource = new RailResource();
        resource.setFilename(name);
        resource.setMediaType(mediaType(bytes));
        resource.setPayload(bytes);
        resource.setByteCount(bytes.length);
        resource.setVisibility(visibility);
        mapper.upload(project,section,resource,actor);
        return CommonResponse.buildSuccess(true);
    }

    @LoginRequired @GetMapping("/{id}")
    public ResponseEntity<byte[]> read(@PathVariable int project,@PathVariable int section,@PathVariable int id,
                                        @RequestParam(defaultValue="false") boolean download) {
        access.scope(RequestContextUtil.getCurrentUserId(),project,section);
        RailResource resource = mapper.resource(project,id);
        if (resource == null) throw new CommonBizException("资料不存在或无权取阅");
        String disposition = download || "application/zip".equals(resource.getMediaType()) ? "attachment" : "inline";
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(resource.getMediaType()))
                .header("Cache-Control","private, no-store").header("X-Content-Type-Options","nosniff")
                .header("Content-Security-Policy","sandbox")
                .header("Content-Disposition",ContentDisposition.builder(disposition)
                        .filename(resource.getFilename(),StandardCharsets.UTF_8).build().toString())
                .body(resource.getPayload());
    }

    private String mediaType(byte[] bytes) {
        String signature = new String(bytes,0,Math.min(bytes.length,16),StandardCharsets.ISO_8859_1);
        if (signature.startsWith("%PDF-")) return "application/pdf";
        if (signature.startsWith("\u0089PNG\r\n\u001a\n")) return "image/png";
        if (signature.startsWith("\u00ff\u00d8\u00ff")) return "image/jpeg";
        if (signature.startsWith("ftyp",4)) return "video/mp4";
        if (signature.startsWith("PK\003\004") || signature.startsWith("PK\005\006")) return "application/zip";
        throw new CommonBizException("请选择 PDF、PNG、JPEG、MP4 或 ZIP 文件");
    }
}
