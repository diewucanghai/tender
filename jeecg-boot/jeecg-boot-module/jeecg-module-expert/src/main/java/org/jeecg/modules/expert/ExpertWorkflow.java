package org.jeecg.modules.expert;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;
/** Single-company pilot. Task rows serialize all decisions and communication intents. */
@Service
@Transactional
public class ExpertWorkflow {
    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();
    public ExpertWorkflow(JdbcTemplate jdbc) {
        this.jdbc=jdbc;
    }
    static String uuid() {
        return UUID.randomUUID().toString();
    }
    static void require(boolean ok,String why) {
        if(!ok)throw new IllegalArgumentException(why);
    }
    static String text(JSONObject j,String key) {
        return Objects.toString(j.get(key),"").trim();
    }
    static JSONArray arr(JSONObject j,String key) {
        JSONArray a=j.getJSONArray(key);
        if(a==null) {
            a=new JSONArray();
            j.put(key,a);
        }
        return a;
    }
    static List<JSONObject> objects(JSONObject j,String key) {
        return arr(j,key).stream().map(o->(JSONObject)o).toList();
    }
    static JSONObject fields(JSONObject src,String... keys) {
        JSONObject out=new JSONObject();
        for(String k:keys)if(src.containsKey(k))out.put(k,src.get(k));
        return out;
    }
    private JSONObject read(String kind,String id,boolean lock) {
        var list=jdbc.query("select payload from tender_expert_record where kind=? and id=?"+(lock?" for update":""),(rs,i)->JSON.parseObject(rs.getString(1)),kind,id);
        require(!list.isEmpty(),"记录不存在");
        return list.get(0);
    }
    List<JSONObject> list(String kind,String owner) {
        return jdbc.query("select payload from tender_expert_record where kind=?"+(owner==null?"":" and owner_id=?")+" order by id",(rs,i)->JSON.parseObject(rs.getString(1)),owner==null?new Object[] {
            kind
        }
        :new Object[] {
            kind,owner
        });
    }
    private void insert(String kind,JSONObject j,String owner) {
        j.put("revision",1);
        jdbc.update("insert into tender_expert_record(kind,id,owner_id,revision,payload) values(?,?,?,?,?)",kind,j.getString("id"),owner,1,j.toJSONString());
    }
    private void update(String kind,JSONObject j) {
        int r=j.getIntValue("revision");
        j.put("revision",r+1);
        require(jdbc.update("update tender_expert_record set revision=?,payload=? where kind=? and id=? and revision=?",r+1,j.toJSONString(),kind,j.getString("id"),r)==1,"版本冲突，请刷新");
    }
    private void event(String task,String key,String type,String actor,String detail) {
        jdbc.update("insert into tender_expert_event(id,task_id,request_key,event_type,actor,detail) values(?,?,?,?,?,?)",uuid(),task,key,type,actor,detail);
    }
    private boolean seen(String task,String key) {
        return jdbc.queryForObject("select count(*) from tender_expert_event where task_id=? and request_key=?",Integer.class,task,key)>0;
    }
    List<Map<String,Object>> history(String id) {
        return jdbc.queryForList("select event_type,actor,detail,created_at from tender_expert_event where task_id=? order by created_at,id",id);
    }
    private static String[] keys(String kind) {
        return switch(kind) {
            case "category"->new String[] {
                "library","code","name","parent","mapping","sort","active"
            };
            case "expert"->new String[] {
                "name","unit","phone","identity","title","regions","categories","certificates","avoid","bad","active","score","attendance"
            };
            case "rule"->new String[] {
                "name","ratio","banBad"
            };
            default->throw new IllegalArgumentException("未知数据类别");
        };
    }
    public JSONObject saveMaster(String kind,JSONObject body,String actor) {
        String[] allowed=keys(kind);
        JSONObject j=fields(body,allowed);
        String id=text(body,"id");
        JSONObject old=id.isEmpty()?null:read(kind,id,true);
        if(old!=null)require(body.getIntValue("revision")==old.getIntValue("revision"),"版本冲突");
        j.put("id",old==null?uuid():id);
        require(!text(j,"name").isEmpty(),"名称必填");
        if(kind.equals("expert")) {
            require(!text(j,"unit").isBlank()&&text(j,"phone").matches("1[0-9]{10}"),"单位或手机号错误");
            String doc=text(j,"identity");
            require(doc.isEmpty()||doc.matches("[0-9]{17}[0-9Xx]"),"证件格式错误");
            require(!arr(j,"regions").isEmpty()&&!arr(j,"categories").isEmpty(),"地区、专业必填");
            for(Object k:arr(j,"categories"))require(read("category",k.toString(),false).getBooleanValue("active"),"专业已停用");
        }
        else if(kind.equals("category")) {
            require(!text(j,"library").isBlank()&&!text(j,"code").isBlank(),"库及专业代码必填");
            String parent=text(j,"parent");
            Set<String> visited=new HashSet<>(Set.of(j.getString("id")));
            while(!parent.isBlank()) {
                require(visited.add(parent),"分类循环");
                JSONObject p=read(kind,parent,false);
                require(text(j,"library").equals(text(p,"library")),"不能跨库挂靠");
                parent=text(p,"parent");
            }
        }
        else require(j.getIntValue("ratio")>=1&&j.getIntValue("ratio")<=10,"比例范围1—10");
        if(kind.equals("expert")&&!text(j,"identity").isBlank())require(list(kind,null).stream().noneMatch(row->!text(row,"id").equals(id)&&text(row,"identity").equalsIgnoreCase(text(j,"identity"))),"身份证重复");
        if(kind.equals("category"))require(list(kind,null).stream().noneMatch(row->!text(row,"id").equals(id)&&text(row,"library").equals(text(j,"library"))&&text(row,"code").equals(text(j,"code"))),"库内专业代码重复");
        if(kind.equals("category")||kind.equals("expert")) {
            String val=kind.equals("category")?text(j,"library")+"/"+text(j,"code"):text(j,"identity").toUpperCase(Locale.ROOT);
            jdbc.update("delete from tender_expert_unique_key where kind=? and record_id=?",kind,text(j,"id"));
            if(!val.isBlank())try {
                jdbc.update("insert into tender_expert_unique_key(kind,value_hash,record_id) values(?,?,?)",kind,digest(kind,val),text(j,"id"));
            }
            catch(org.springframework.dao.DuplicateKeyException ex) {
                throw new IllegalArgumentException("唯一标识重复");
            }
        }
        if(old==null)insert(kind,j,actor);
        else {
            j.put("revision",old.get("revision"));
            update(kind,j);
        }
        event(j.getString("id"),uuid(),old==null?"CREATE":"UPDATE",actor,"版本 "+j.getIntValue("revision"));
        jdbc.update("insert into tender_expert_version(kind,record_id,revision,payload) values(?,?,?,?)",kind,text(j,"id"),j.getIntValue("revision"),j.toJSONString());
        return j;
    }
    public JSONArray importExperts(JSONArray rows,String actor) {
        require(rows!=null&&!rows.isEmpty()&&rows.size()<=500,"一次导入1–500行");
        JSONArray result=new JSONArray();
        for(int i=0;i<rows.size();i++) {
            try {
                JSONObject j=rows.getJSONObject(i);
                require(!j.containsKey("id"),"导入不覆盖已有档案");
                result.add(saveMaster("expert",j,actor));
            }
            catch(IllegalArgumentException e) {
                throw new IllegalArgumentException("第"+(i+1)+"行："+e.getMessage());
            }
        }
        return result;
    }
    public List<JSONObject> versions(String kind,String id) {
        keys(kind);
        return jdbc.query("select payload from tender_expert_version where kind=? and record_id=? order by revision desc",(r,i)->JSON.parseObject(r.getString(1)),kind,id);
    }
    public JSONObject classify(String action,String id,JSONObject b,String actor) {
        JSONObject source=read("category",id,true);
        require(source.getBooleanValue("active")&&source.getIntValue("revision")==b.getIntValue("revision"),"源分类已变更");
        JSONArray result=new JSONArray();
        if(action.equals("split")) {
            JSONArray children=arr(b,"children");
            require(children.size()>=2,"至少两个新专业");
            for(Object item:children) {
                JSONObject child=fields((JSONObject)item,"name","code","mapping","sort");
                child.put("parent",id);
                child.put("active",true);
                child.put("library",source.get("library"));
                result.add(saveMaster("category",child,actor));
            }
        }
        else if(action.equals("merge")) {
            JSONObject dest=read("category",text(b,"target"),true);
            require(!id.equals(text(dest,"id"))&&dest.getBooleanValue("active")&&text(dest,"library").equals(text(source,"library")),"合并目标无效");
            String parent=text(dest,"parent");
            while(!parent.isBlank()) {
                require(!id.equals(parent),"不能合并到自己的子类");
                parent=text(read("category",parent,false),"parent");
            }
            for(JSONObject p:list("expert",null)) {
                JSONArray cats=arr(p,"categories");
                if(cats.remove(id)) {
                    if(!cats.contains(dest.get("id")))cats.add(dest.get("id"));
                    saveMaster("expert",p,actor);
                }
            }
            result.add(dest);
        }
        else throw new IllegalArgumentException("未知分类操作");
        source.put("active",false);
        saveMaster("category",source,actor);
        return JSONObject.of("affected",result,"source",id);
    }
    public JSONArray preview(JSONArray rows) {
        require(rows!=null&&rows.size()<=500,"一次最多500行");
        JSONArray errors=new JSONArray();
        Set<String> docs=new HashSet<>();
        for(JSONObject p:list("expert",null))docs.add(text(p,"identity").toUpperCase(Locale.ROOT));
        for(int i=0;i<rows.size();i++) {
            JSONObject p=rows.getJSONObject(i);
            List<String> problems=new ArrayList<>();
            if(text(p,"name").isBlank()||text(p,"unit").isBlank())problems.add("姓名及单位必填");
            if(!text(p,"phone").matches("1[0-9]{10}"))problems.add("电话格式错误");
            String doc=text(p,"identity").toUpperCase(Locale.ROOT);
            if(!doc.isEmpty()&&(!doc.matches("[0-9]{17}[0-9X]")||!docs.add(doc)))problems.add("证件格式错误或重复");
            if(arr(p,"regions").isEmpty()||arr(p,"categories").isEmpty())problems.add("地区、专业必填");
            for(Object c:arr(p,"categories")) {
                try {
                    require(read("category",c.toString(),false).getBooleanValue("active"),"停用");
                }
                catch(IllegalArgumentException ex) {
                    problems.add("专业不存在或停用");
                }
            }
            if(!problems.isEmpty())errors.add(JSONObject.of("row",i+1,"errors",problems));
        }
        return errors;
    }
    public JSONArray exportExperts(String actor) {
        JSONArray out=new JSONArray();
        for(JSONObject p:list("expert",null))out.add(fields(p,"id","name","unit","title","regions","categories","active"));
        event("master-export",uuid(),"EXPORT",actor,"条数 "+out.size());
        return out;
    }
    public String draft(JSONObject b,String actor) {
        return createDraft(b,actor,"");
    }
    public String linkedDraft(JSONObject b,String actor,String projectId){require(!projectId.isBlank(),"缺少业务项目");return createDraft(b,actor,projectId);}
    private String createDraft(JSONObject b,String actor,String projectId){
        JSONObject j=fields(b,"project","purchase","owner","start","end","total","experts","owners","avoid","groups");
        j.put("id",uuid());
        j.put("manager",actor);
        if(!projectId.isEmpty())j.put("linkedProject",projectId);
        j.put("state","DRAFT");
        j.put("phase","DRAFT");
        insert("task",j,actor);
        event(text(j,"id"),uuid(),"DRAFT",actor,"新建申请");
        return text(j,"id");
    }
    public JSONArray directory(String kind){require(Set.of("category","rule").contains(kind),"目录无效");JSONArray out=new JSONArray();for(JSONObject r:list(kind,null))if(!kind.equals("category")||r.getBooleanValue("active"))out.add(fields(r,"id","name","library","code","revision","ratio"));return out;}
    /** Local calls only; lock the task in the same transaction as project ownership/sealing. */
    public void handover(String id,String project,String previous,String next){JSONObject t=read("task",id,true);require(project.equals(text(t,"linkedProject"))&&previous.equals(text(t,"manager"))&&!t.getBooleanValue("sealed"),"专家任务归属不一致");t.put("manager",next);update("task",t);jdbc.update("update tender_expert_record set owner_id=? where kind='task' and id=?",next,id);event(id,uuid(),"HANDOVER",previous,"移交给 "+next);}
    public void sealForProject(String id,String project,int expected,String actor){JSONObject t=read("task",id,true);require(project.equals(text(t,"linkedProject"))&&"CONFIRMED".equals(text(t,"phase"))&&expected==t.getIntValue("rosterVersion"),"专家名单已变更，请刷新凭据");t.put("sealed",true);update("task",t);event(id,uuid(),"SEAL",actor,"业务卷宗封存");}
    private void validate(JSONObject j) {
        require(!text(j,"project").isBlank()&&j.getIntValue("purchase")>0&&!text(j,"owner").isBlank(),"项目、次数、招标人必填");
        try {
            var start=LocalDateTime.parse(text(j,"start"));
            require(text(j,"end").isEmpty()||!LocalDateTime.parse(text(j,"end")).isBefore(start),"结束时间早于开始");
        }
        catch(java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("评审时间格式错误");
        }
        for(String key:List.of("total","experts","owners","purchase"))require(text(j,key).matches("[0-9]{1,6}"),"人数和采购次数必须为整数");
        int n=j.getIntValue("total"),e=j.getIntValue("experts"),o=j.getIntValue("owners");
        require(n>=5&&n<=501&&n%2==1&&o>=0&&e+o==n&&3*e>=2*n&&3*o<=n,"评委会组成不合法");
        int sum=0;
        for(JSONObject g:objects(j,"groups")) {
            require(text(g,"count").matches("[0-9]{1,4}"),"每组名额必须为整数");
            int count=g.getIntValue("count");
            require(count>0&&count<=e&&!text(g,"region").isEmpty(),"抽取组地区/人数错误");
            JSONObject c=read("category",text(g,"category"),false);
            require(c.getBooleanValue("active"),"专业已停用");
            g.put("categorySnapshot",fields(c,"id","name","code","library","revision"));
            if(!text(g,"backup").isEmpty()) {
                var bc=read("category",text(g,"backup"),false);
                require(bc.getBooleanValue("active")&&text(c,"library").equals(text(bc,"library")),"备抽专业不可用");
                g.put("backupSnapshot",fields(bc,"id","name","code","revision"));
            }
            sum+=count;
        }
        require(sum==e,"各组名额之和必须等于专家人数");
    }
    static int confirmed(JSONObject t,int group) {
        return (int)objects(t,"queue").stream().filter(c->c.getIntValue("group")==group&&"YES".equals(c.getString("status"))).count();
    }
    private void send(JSONObject t,String kind,String alias) {
        arr(t,"notices").add(JSONObject.of("id",uuid(),"kind",kind,"target",alias,"status","PENDING_PROVIDER","at",LocalDateTime.now().toString()));
    }
    private void fill(JSONObject t) {
        validate(t);
        var people=list("expert",null);
        var used=new HashSet<String>();
        for(JSONObject c:objects(t,"queue"))used.add(text(c,"expertId"));
        int round=t.getIntValue("round")+1;
        t.put("round",round);
        JSONArray groups=arr(t,"groups");
        JSONObject roundProof=JSONObject.of("round",round,"groups",JSON.parseArray(groups.toJSONString()),"rule",t.getJSONObject("rule"),"at",LocalDateTime.now().toString(),"rejected",new JSONArray());
        arr(t,"rounds").add(roundProof);
        for(int i=0;i<groups.size();i++) {
            JSONObject g=groups.getJSONObject(i);
            int need=g.getIntValue("count")-confirmed(t,i);
            if(need<=0)continue;
            final int ix=i;
            if(objects(t,"queue").stream().anyMatch(c->c.getIntValue("group")==ix&&"WAIT".equals(text(c,"status"))))continue;
            List<JSONObject> main=new ArrayList<>(),backup=new ArrayList<>();
            for(JSONObject p:people) {
                String id=text(p,"id");
                if(used.contains(id)||!p.getBooleanValue("active")||t.getJSONObject("rule").getBooleanValue("banBad")&&p.getBooleanValue("bad")||text(p,"unit").equals(text(t,"owner"))||arr(p,"avoid").contains(text(t,"owner"))||arr(t,"avoid").contains(text(p,"unit"))) {
                    if(!used.contains(id))arr(roundProof,"rejected").add(JSONObject.of("id",id,"group",i,"reason",!p.getBooleanValue("active")?"停用":p.getBooleanValue("bad")?"不良标记":"回避/利益冲突"));
                    continue;
                }
                if(arr(p,"regions").contains(text(g,"region"))&&arr(p,"categories").contains(text(g,"category")))main.add(p);
                else if(!text(g,"backup").isEmpty()&&arr(p,"categories").contains(text(g,"backup"))&&arr(p,"regions").contains(text(g,"backupRegion").isBlank()?text(g,"region"):text(g,"backupRegion")))backup.add(p);
            }
            Collections.shuffle(main,random);
            Collections.shuffle(backup,random);
            main.addAll(backup);
            for(var p:main.stream().limit((long)need*t.getJSONObject("rule").getIntValue("ratio")).toList()) {
                used.add(text(p,"id"));
                arr(t,"queue").add(JSONObject.of("expertId",text(p,"id"),"alias","C"+(arr(t,"queue").size()+1),"group",i,"round",round,"status","WAIT","person",fields(p,"name","unit","phone")));
            }
        }
    }
    private JSONObject next(JSONObject t) {
        for(JSONObject c:objects(t,"queue"))if("WAIT".equals(text(c,"status"))&&confirmed(t,c.getIntValue("group"))<arr(t,"groups").getJSONObject(c.getIntValue("group")).getIntValue("count"))return c;
        return null;
    }
    private void schedule(JSONObject t,boolean refill) {
        JSONObject c=next(t);
        if(c==null&&objects(t,"queue").stream().filter(x->"YES".equals(text(x,"status"))).count()==t.getIntValue("experts")) {
            t.put("phase","READY");
            return;
        }
        if(c==null&&refill) {
            fill(t);
            c=next(t);
        }
        if(c==null) {
            t.put("phase","SHORT");
            send(t,"SHORTAGE_SMS","项目经理");
        }
        else {
            t.put("phase","CALLING");
            String nextAlias=text(c,"alias");
            if(objects(t,"notices").stream().noneMatch(n->"CALL".equals(text(n,"kind"))&&"PENDING_PROVIDER".equals(text(n,"status"))&&nextAlias.equals(text(n,"target"))))send(t,"CALL",text(c,"alias"));
        }
    }
    private static String digest(String salt,String code) {
        try {
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest((salt+":"+code).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        }
        catch(java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
    /** Simulated handset inbox only. Never expose on a real public callback route. */
    public String issueDemoCode(String id,String alias,String actor) {
        JSONObject t=read("task",id,true);
        require(!t.getBooleanValue("sealed"),"卷宗已封存");
        JSONObject c=objects(t,"queue").stream().filter(x->alias.equals(text(x,"alias"))&&"YES".equals(text(x,"status"))).findFirst().orElseThrow(()->new IllegalArgumentException("没有已确认席位"));
        String code=String.format("%06d",random.nextInt(1000000));
        String salt=uuid();
        c.put("salt",salt);
        c.put("digest",digest(salt,code));
        c.put("expires",System.currentTimeMillis()+600000);
        c.put("attempts",0);
        update("task",t);
        event(id,uuid(),"ISSUE_CODE",actor,alias+" 模拟请假码已签发");
        return code;
    }
    public void command(String id,String action,JSONObject b,String actor) {
        JSONObject t=read("task",id,true);
        if(Set.of("edit","submit","cancel","confirm","adjust").contains(action))require(actor.equals(text(t,"manager")),"无权办理该项目");
        String key=text(b,"requestId");
        require(!key.isBlank()&&key.length()<=90,"requestId 必填");
        if(seen(id,key))return;
        require(!t.getBooleanValue("sealed"),"卷宗已封存，不能变更评委名单");
        String phase=text(t,"phase"),detail=action;
        switch(action) {
            case "edit"-> {
                require(phase.equals("DRAFT"),"仅草稿可编辑");
                if(t.containsKey("linkedProject"))for(String k:List.of("project","purchase","owner"))require(!b.containsKey(k)||text(t,k).equals(text(b,k)),"项目关联不可更改");
                t.putAll(fields(b,"project","purchase","owner","start","end","total","experts","owners","avoid","groups"));
            }
            case "submit"-> {
                require(phase.equals("DRAFT"),"已提交或取消");
                validate(t);
                t.put("state","SUBMITTED");
                t.put("phase","PENDING");
            }
            case "cancel"-> {
                require(Set.of("DRAFT","PENDING").contains(phase),"已开始抽取，不可取消");
                t.put("state","CANCELLED");
                t.put("phase","CANCELLED");
            }
            case "adjust"-> {
                require(phase.equals("SHORT"),"非缺额状态");
                int ix=b.getIntValue("group");
                require(ix>=0&&ix<arr(t,"groups").size(),"组号错误");
                JSONObject g=arr(t,"groups").getJSONObject(ix);
                g.putAll(fields(b,"backup","backupRegion"));
                validate(t);
                detail="调整组 "+ix+" 的备选专业 "+text(g,"backup");
            }
            case "draw"-> {
                require(Set.of("PENDING","SHORT").contains(phase),"当前不能抽取");
                validate(t);
                if(phase.equals("PENDING"))t.put("rule",read("rule",text(b,"ruleId"),false));
                fill(t);
                t.put("state","DRAWN");
                schedule(t,false);
                detail="轮次 "+t.getIntValue("round")+"；规则版本 "+t.getJSONObject("rule").getIntValue("revision");
            }
            case "call"-> {
                require(phase.equals("CALLING"),"非外呼状态");
                JSONObject c=next(t);
                require(c!=null&&text(b,"alias").equals(text(c,"alias")),"不是当前顺位");
                String result=text(b,"result");
                require(Set.of("YES","REJECT","NO_ANSWER").contains(result),"未知回执");
                c.put("status",result);
                for(JSONObject n:objects(t,"notices"))if("CALL".equals(text(n,"kind"))&&text(c,"alias").equals(text(n,"target"))) {
                    n.put("status",result);
                }
                if(result.equals("YES"))send(t,"REMINDER_SMS",text(c,"alias"));
                schedule(t,true);
                detail=text(c,"alias")+":"+result;
            }
            case "leave"-> {
                JSONObject c=objects(t,"queue").stream().filter(x->text(x,"alias").equals(text(b,"alias"))&&"YES".equals(text(x,"status"))).findFirst().orElseThrow(()->new IllegalArgumentException("非已确认成员"));
                require(!text(b,"reason").isBlank()&&text(b,"reason").length()<=150,"请假原因必填");
                String input=text(b,"code");
                boolean ok=c.getIntValue("attempts")<5&&c.getLongValue("expires")>System.currentTimeMillis()&&input.matches("[0-9]{6}")&&java.security.MessageDigest.isEqual(text(c,"digest").getBytes(java.nio.charset.StandardCharsets.US_ASCII),digest(text(c,"salt"),input).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                c.put("attempts",c.getIntValue("attempts")+1);
                detail=text(c,"alias")+":"+(ok?"核验通过":"核验失败")+":"+text(b,"reason");
                if(ok) {
                    c.put("status","LEAVE");
                    t.put("state","DRAWN");
                    schedule(t,true);
                }
            }
            case "sms"-> {
                JSONObject n=objects(t,"notices").stream().filter(x->text(x,"id").equals(text(b,"noticeId"))&&text(x,"kind").endsWith("SMS")).findFirst().orElseThrow(()->new IllegalArgumentException("未知短信流水"));
                String status=text(b,"result");
                require(Set.of("FAILED","DELIVERED").contains(status)&&!"DELIVERED".equals(text(n,"status")),"短信状态无效");
                n.put("status",status);
                detail=text(n,"id")+":"+status;
            }
            case "return"-> {
                require(phase.equals("READY"),"名单未补齐");
                t.put("state","RETURNED");
                t.put("phase","RETURNED");
                arr(t,"returns").add(JSONObject.of("at",LocalDateTime.now().toString(),"aliases",objects(t,"queue").stream().filter(c->"YES".equals(text(c,"status"))).map(c->text(c,"alias")).toList()));
            }
            case "confirm"-> {
                require(phase.equals("RETURNED"),"没有待确认名单");
                t.put("phase","CONFIRMED");
                t.put("rosterVersion",t.getIntValue("rosterVersion")+1);
            }
            case "open"-> {
                require(!t.getBooleanValue("opened"),"已登记开标");
                t.put("opened",true);
            }
            default->throw new IllegalArgumentException("未知操作");
        }
        event(id,key,action,actor,detail);
        update("task",t);
    }
    public JSONObject view(String id,String actor,boolean all,boolean sensitive) {
        JSONObject t=read("task",id,false);
        require(all||actor.equals(text(t,"manager")),"无权查看该项目");
        boolean reveal=sensitive&&t.getBooleanValue("opened");
        for(JSONObject r:objects(t,"rounds")) {
            JSONArray rejected=arr(r,"rejected");
            r.put("excludedCount",rejected.size());
            if(!reveal||!all)r.remove("rejected");
        }
        for(JSONObject c:objects(t,"queue")) {
            c.remove("expertId");
            for(String secret:List.of("salt","digest","expires","attempts"))c.remove(secret);
            if(!reveal)c.remove("person");
        }
        return t;
    }
    public JSONObject profile(String id,String actor) {
        JSONObject p=read("expert",id,false);
        JSONArray appearances=new JSONArray();
        for(JSONObject t:list("task",null)) {
            if(!t.getBooleanValue("opened")||!"CONFIRMED".equals(text(t,"phase")))continue;
            for(JSONObject c:objects(t,"queue"))if(id.equals(text(c,"expertId"))&&"YES".equals(text(c,"status")))appearances.add(fields(t,"project","purchase","start","end"));
        }
        p.put("confirmedProjects",appearances);
        event(id,uuid(),"PROFILE",actor,"授权查阅档案");
        return p;
    }
    public JSONArray tasks(String actor,boolean all) {
        JSONArray out=new JSONArray();
        for(JSONObject t:list("task",all?null:actor))out.add(fields(t,"id","project","purchase","state","phase","round","revision"));
        return out;
    }
    public JSONObject evidence(String id,String actor,boolean all,boolean sensitive) {
        JSONObject t=view(id,actor,all,sensitive);
        event(id,uuid(),"EVIDENCE",actor,"调阅抽取凭据");
        t.put("history",history(id));
        return t;
    }
}
