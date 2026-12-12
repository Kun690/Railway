package com.life.bank.palm.web.controller.rail;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.common.result.CommonResponse;
import com.life.bank.palm.common.result.PageResult;
import com.life.bank.palm.dao.rail.RailPerson;
import com.life.bank.palm.dao.rail.RailScope;
import com.life.bank.palm.service.rail.RailRosterService;
import com.life.bank.palm.web.anotations.LoginRequired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

@RestController
@Profile("railway")
@RequestMapping("/rail")
public class RailRosterController {
    private static final String PEOPLE = "/projects/{project}/sections/{section}/people";
    private final RailRosterService service;
    private final Path credentials;

    public RailRosterController(RailRosterService service, @Value("${rail.credential-directory}") String directory) {
        this.service = service;
        this.credentials = Paths.get(directory);
    }

    @LoginRequired
    @GetMapping("/scopes")
    public CommonResponse<List<RailScope>> scopes() {
        return CommonResponse.buildSuccess(service.scopes());
    }

    @LoginRequired
    @GetMapping(PEOPLE)
    public CommonResponse<PageResult<RailPerson>> people(@PathVariable int project, @PathVariable int section,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return CommonResponse.buildSuccess(service.people(project, section, page, size));
    }

    @LoginRequired
    @GetMapping(PEOPLE + "/{id}")
    public CommonResponse<RailPerson> person(@PathVariable int project, @PathVariable int section, @PathVariable int id) {
        return CommonResponse.buildSuccess(service.person(project, section, id));
    }

    @LoginRequired
    @GetMapping(PEOPLE + "/{id}/credential")
    public Object credential(@PathVariable int project, @PathVariable int section, @PathVariable int id) {
        RailPerson person = service.person(project, section, id);
        Path file = credentials.resolve(id + ".txt");
        if (!person.isHasCredentialFile() || !Files.isRegularFile(file)) {
            throw new CommonBizException("此档案没有可下载的持证材料");
        }
        return ResponseEntity.ok().header("Cache-Control", "private, no-store")
                .header("Content-Disposition", "attachment; filename=credential-" + id + ".txt")
                .header("Content-Type", "text/plain;charset=UTF-8").body(new FileSystemResource(file.toFile()));
    }
}
