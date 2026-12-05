package org.jeecg.modules.tender;
import com.alibaba.fastjson2.JSONObject;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.jeecg.common.api.vo.Result;
import org.jeecg.common.system.vo.LoginUser;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
@RestController @RequestMapping("/tender/business")
@ConditionalOnProperty(name="tender.business.enabled",havingValue="true")
public class BusinessController {
    private final BusinessWorkflow service;
    public BusinessController(BusinessWorkflow service) {
        this.service=service;
    }
    private BusinessWorkflow.User user() {
        var s=SecurityUtils.getSubject();
        if(!(s.getPrincipal() instanceof LoginUser u))throw new org.apache.shiro.authz.UnauthenticatedException();
        return new BusinessWorkflow.User(u.getId(),s.isPermitted("tender:business:supervise"),s.isPermitted("tender:business:approve"),s.isPermitted("tender:business:archive"));
    }
    void permit(String action) {
        SecurityUtils.getSubject().checkPermission("tender:business:"+action);
    }
    @GetMapping("/choices/{kind}") @RequiresPermissions("tender:business:edit") public Result<?> choices(@PathVariable("kind") String k,@RequestParam(value="owner",defaultValue="") String owner){return Result.OK(service.choices(k,owner));}
    @GetMapping("/master/{kind}") @RequiresPermissions("tender:business:master") public Result<?> masters(@PathVariable("kind") String k) {
        return Result.OK(service.masters(k));
    }
    @PostMapping("/master/{kind}") public Result<?> master(@PathVariable("kind") String k,@RequestBody JSONObject b) {
        permit(k.equals("template")?"configure":"master");
        return Result.OK(service.saveMaster(k,b,user()));
    }
    @GetMapping("/owner/{id}") @RequiresPermissions("tender:business:master") public Result<?> owner(@PathVariable("id") String id) {
        return Result.OK(service.profile(id,user()));
    }
    @PostMapping("/owner/{id}/rate") @RequiresPermissions("tender:business:master") public Result<?> rate(@PathVariable("id") String id,@RequestBody JSONObject b) {
        service.rate(id,BusinessWorkflow.required(b,"note"),user());
        return Result.OK();
    }
    @PostMapping("/projects") @RequiresPermissions("tender:business:edit") public Result<?> create(@RequestBody JSONObject b) {
        return Result.OK(service.create(b,user()));
    }
    @GetMapping("/projects/{id}") @RequiresPermissions("tender:business:read") public Result<?> project(@PathVariable("id") String id) {
        return Result.OK(service.browse(id,user()));
    }
    @PostMapping("/projects/{id}/{action}") public Result<?> command(@PathVariable("id") String id,@PathVariable("action") String a,@RequestBody JSONObject b) {
        permit(switch(a) {
            case "approve","reject"->"approve";case "receive"->"archive";default->"edit";
        });
        return Result.OK(service.command(id,a,b,user()));
    }
    @PostMapping("/projects/{id}/files") @RequiresPermissions("tender:business:edit") public Result<?> upload(@PathVariable("id") String id,@RequestParam("slot") String slot,@RequestParam("file") MultipartFile f)throws IOException {
        BusinessWorkflow.check(f.getSize()<=4*1024*1024,"单文件上限4 MiB");
        return Result.OK(JSONObject.of("id",service.upload(id,slot,f.getOriginalFilename(),f.getBytes(),user())));
    }
    @GetMapping("/projects/{id}/files") @RequiresPermissions("tender:business:read") public Result<?> files(@PathVariable("id") String id) {
        return Result.OK(service.files(id,user()));
    }
    @GetMapping("/projects/{id}/checklist") @RequiresPermissions("tender:business:read") public Result<?> checklist(@PathVariable("id") String id) {
        return Result.OK(service.checklist(id,user()));
    }
    @GetMapping("/projects/{id}/history") @RequiresPermissions("tender:business:read") public Result<?> history(@PathVariable("id") String id) {
        return Result.OK(service.history(id,user()));
    }
    private ResponseEntity<byte[]> attachment(String name,byte[] data) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(name,StandardCharsets.UTF_8).build().toString()).header("X-Content-Type-Options","nosniff").cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_OCTET_STREAM).body(data);
    }
    @GetMapping("/projects/{id}/files/{fid}") @RequiresPermissions("tender:business:download") public ResponseEntity<byte[]> file(@PathVariable("id") String id,@PathVariable("fid") String fid) {
        return attachment(fid+".bin",service.file(id,fid,user()));
    }
    @GetMapping("/projects/{id}/bundle") @RequiresPermissions("tender:business:download") public ResponseEntity<byte[]> bundle(@PathVariable("id") String id) {
        return attachment(id+".zip",service.pack(id,user()));
    }
    @GetMapping("/projects/{id}/letter") @RequiresPermissions("tender:business:download") public ResponseEntity<byte[]> letter(@PathVariable("id") String id,@RequestParam("name") String name) {
        return attachment("结果通知书.txt",service.letter(id,name,user()).getBytes(StandardCharsets.UTF_8));
    }
    @GetMapping("/archives") @RequiresPermissions("tender:business:read") public Result<?> archives(@RequestParam Map<String,String> filter) {
        return Result.OK(service.archiveSearch(user(),new JSONObject(filter)));
    }
    @GetMapping("/report") @RequiresPermissions("tender:business:read") public Result<?> report(@RequestParam Map<String,String> filter) {
        return Result.OK(service.report(user(),new JSONObject(filter)));
    }
    @GetMapping("/todo") @RequiresPermissions("tender:business:read") public Result<?> todo() {
        return Result.OK(service.todo(user()));
    }
    @GetMapping("/export") @RequiresPermissions("tender:business:export") public ResponseEntity<byte[]> export(@RequestParam Map<String,String> filter) {
        return attachment("经营台账.csv",("﻿"+service.export(user(),new JSONObject(filter))).getBytes(StandardCharsets.UTF_8));
    }
    @PostMapping("/favorites") @RequiresPermissions("tender:business:read") public Result<?> fav(@RequestBody JSONObject b) {
        service.favorite(b,user());
        return Result.OK();
    }
    @GetMapping("/favorites") @RequiresPermissions("tender:business:read") public Result<?> favorites() {
        return Result.OK(service.favorites(user()));
    }
    @ExceptionHandler( {
        IllegalArgumentException.class,java.time.DateTimeException.class
    }) public Result<?> invalid(RuntimeException e) {
        return Result.error(e.getMessage());
    }
}
