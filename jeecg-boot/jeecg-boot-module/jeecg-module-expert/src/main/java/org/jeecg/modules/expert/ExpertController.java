package org.jeecg.modules.expert;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.jeecg.common.api.vo.Result;
import org.jeecg.common.system.vo.LoginUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.util.Set;
@RestController
@RequestMapping("/tender/expert")
@ConditionalOnProperty(name="tender.expert.enabled",havingValue="true")
public class ExpertController {
    private final ExpertWorkflow svc;
    private final boolean simulated;
    public ExpertController(ExpertWorkflow svc,@Value("${tender.expert.simulated-channel:false}")boolean simulated) {
        this.svc=svc;
        this.simulated=simulated;
    }
    private String actor() {
        Object p=SecurityUtils.getSubject().getPrincipal();
        if(!(p instanceof LoginUser u))throw new org.apache.shiro.authz.UnauthenticatedException();
        return u.getId();
    }
    private boolean has(String code) {
        return SecurityUtils.getSubject().isPermitted("tender:expert:"+code);
    }
    private void permit(String code) {
        SecurityUtils.getSubject().checkPermission("tender:expert:"+code);
    }
    @GetMapping("/choices/{kind}") public Result<?> choices(@PathVariable("kind") String k){if(!has("read")&&!has("maintain"))permit("operate");return Result.OK(svc.directory(k));}
    @GetMapping("/master/{kind}") public Result<?> master(@PathVariable("kind") String kind) {
        permit("maintain");
        ExpertWorkflow.require(Set.of("expert","category","rule").contains(kind),"未知类别");
        return Result.OK(svc.list(kind,null));
    }
    @PostMapping("/master/{kind}") @RequiresPermissions("tender:expert:maintain") public Result<?> save(@PathVariable("kind") String kind,@RequestBody JSONObject b) {
        return Result.OK(svc.saveMaster(kind,b,actor()));
    }
    @PostMapping("/import") @RequiresPermissions("tender:expert:maintain") public Result<?> batch(@RequestBody JSONArray rows) {
        return Result.OK(svc.importExperts(rows,actor()));
    }
    @GetMapping("/master/{kind}/{id}/versions") @RequiresPermissions("tender:expert:maintain") public Result<?> versions(@PathVariable("kind") String kind,@PathVariable("id") String id) {
        return Result.OK(svc.versions(kind,id));
    }
    @PostMapping("/category/{id}/{action}") @RequiresPermissions("tender:expert:maintain") public Result<?> classify(@PathVariable("id") String id,@PathVariable("action") String action,@RequestBody JSONObject b) {
        return Result.OK(svc.classify(action,id,b,actor()));
    }
    @PostMapping("/import/preview") @RequiresPermissions("tender:expert:maintain") public Result<?> preview(@RequestBody JSONArray rows) {
        return Result.OK(svc.preview(rows));
    }
    @GetMapping("/profile/{id}") @RequiresPermissions("tender:expert:maintain") public Result<?> profile(@PathVariable("id") String id) {
        return Result.OK(svc.profile(id,actor()));
    }
    @GetMapping("/export") @RequiresPermissions("tender:expert:export") public Result<?> export() {
        return Result.OK(svc.exportExperts(actor()));
    }
    @PostMapping("/tasks") @RequiresPermissions("tender:expert:apply") public Result<?> draft(@RequestBody JSONObject b) {
        return Result.OK(JSONObject.of("id",svc.draft(b,actor())));
    }
    @GetMapping("/tasks") @RequiresPermissions("tender:expert:read") public Result<?> tasks() {
        return Result.OK(svc.tasks(actor(),has("operate")));
    }
    @GetMapping("/tasks/{id}") @RequiresPermissions("tender:expert:read") public Result<?> view(@PathVariable("id") String id) {
        return Result.OK(svc.view(id,actor(),has("operate"),has("sensitive")));
    }
    @GetMapping("/tasks/{id}/evidence") @RequiresPermissions("tender:expert:evidence") public Result<?> evidence(@PathVariable("id") String id) {
        return Result.OK(svc.evidence(id,actor(),has("operate"),has("sensitive")));
    }
    @PostMapping("/tasks/{id}/{action}") public Result<?> command(@PathVariable("id") String id,@PathVariable("action") String action,@RequestBody JSONObject b) {
        switch(action) {
            case "edit","submit","cancel","adjust","confirm"->permit("apply");
            case "draw","return"->permit("operate");
            case "open"->permit("opening");
            case "call","leave","sms"-> {
                permit("simulate");
                ExpertWorkflow.require(simulated,"模拟通道未启用");
            }
            default->throw new IllegalArgumentException("未知操作");
        }
        svc.command(id,action,b,actor());
        return Result.OK();
    }
    @PostMapping("/tasks/{id}/demo-code/{alias}") @RequiresPermissions("tender:expert:simulate") public Result<?> code(@PathVariable("id") String id,@PathVariable("alias") String alias) {
        ExpertWorkflow.require(simulated,"模拟通道未启用");
        return Result.OK(JSONObject.of("code",svc.issueDemoCode(id,alias,actor())));
    }
    @ExceptionHandler(IllegalArgumentException.class) public Result<?> invalid(IllegalArgumentException e) {
        return Result.error(e.getMessage());
    }
}
