package org.jeecg.modules.tender;
import com.alibaba.fastjson2.*;
import org.jeecg.modules.expert.ExpertWorkflow;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.io.*;
import java.math.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.zip.*;
@Service @Transactional
public class BusinessWorkflow {
    public record User(String id, boolean supervise, boolean approve, boolean archive) {
    }
    public static final List<String> METHODS=List.of("招标","询比","谈判","竞价","直接采购");
    static final List<List<String>> SLOTS=List.of(List.of(),List.of("委托函","代理合同"),List.of("采购文件定稿","公告凭证","澄清答疑"),List.of("开标一览表","签到表","响应文件"),List.of("抽取记录"),List.of("评审报告"),List.of("公示凭证","通知书回执","异议材料"));
    private final JdbcTemplate sql;
    private final ExpertWorkflow expert;
    private final Clock clock;
    private final java.util.function.BiPredicate<String,String> permitted;
    @org.springframework.beans.factory.annotation.Autowired
    public BusinessWorkflow(JdbcTemplate sql,ExpertWorkflow expert,org.jeecg.common.api.CommonAPI directory) { this(sql,expert,Clock.systemDefaultZone(),(user,code)->directory.queryUserAuths(user).stream().filter(v->v!=null&&!v.isBlank()).map(org.apache.shiro.authz.permission.WildcardPermission::new).anyMatch(grant->grant.implies(new org.apache.shiro.authz.permission.WildcardPermission(code)))); }
    BusinessWorkflow(JdbcTemplate sql,ExpertWorkflow expert,Clock clock,java.util.function.BiPredicate<String,String> permitted) {
        this.permitted=permitted;
        this.clock=clock;
        this.sql=sql;
        this.expert=expert;
    }
    static void check(boolean b,String msg) {
        if(!b)throw new IllegalArgumentException(msg);
    }
    static String id() {
        return UUID.randomUUID().toString();
    }
    static String str(JSONObject j,String k) {
        return Objects.toString(j.get(k),"").trim();
    }
    static JSONObject pick(JSONObject j,String keys) {
        JSONObject r=new JSONObject();
        for(String k:keys.split(" "))if(j.containsKey(k))r.put(k,j.get(k));
        return r;
    }
    static JSONObject obj(JSONObject j,String k) {
        return j.getJSONObject(k);
    }
    static JSONArray array(JSONObject j,String k) {
        return j.getJSONArray(k)==null?new JSONArray():j.getJSONArray(k);
    }
    static BigDecimal num(JSONObject j,String k) {
        BigDecimal n=j.getBigDecimal(k);
        return n==null?BigDecimal.ZERO:n;
    }
    static String required(JSONObject j,String k) {
        String v=str(j,k);
        check(!v.isEmpty(),"缺少字段："+k);
        return v;
    }
    static void date(JSONObject j,String k,boolean mandatory) {
        String v=mandatory?required(j,k):str(j,k);
        if(!v.isEmpty())LocalDate.parse(v);
    }
    static JSONObject one(List<JSONObject> r) {
        check(r.size()==1,"记录不存在");
        return r.get(0);
    }
    void log(String entity,User u,String action,String detail) {
        sql.update("insert into tender_biz_log(id,entity_id,actor,action_name,detail) values(?,?,?,?,?)",id(),entity,u.id,action,detail);
    }
    List<JSONObject> query(String statement,Object...args) {
        return sql.query(statement,(rs,i)->JSON.parseObject(rs.getString(1)),args);
    }
    JSONObject master(String kind,String id) {
        return one(query("select body from tender_biz_master where kind=? and id=?",kind,id));
    }
    public List<JSONObject> masters(String kind) {
        check(Set.of("owner","contract","template").contains(kind),"未知类别");
        return query("select body from tender_biz_master where kind=? order by code",kind);
    }
    public JSONObject saveMaster(String kind,JSONObject b,User u) {
        String fields=switch(kind) {
            case "owner"->"code name principal industry license bank account capital contact qualifications";
            case "contract"->"code ownerId kind signed start end mode rate amount remark";
            case "template"->"code noticeType days publicDays limit required stages holidays retentionYears";
            default->throw new IllegalArgumentException("未知类别");
        };
        JSONObject j=pick(b,fields);
        String code=required(j,"code");
        check(code.length()<=120,"编号过长");
        if(kind.equals("owner"))required(j,"name");
        if(kind.equals("contract")) {
            master("owner",required(j,"ownerId"));
            check(Set.of("单次","年度开口").contains(str(j,"kind")),"合同类型不正确");
            check(Set.of("固定","费率","按项目累计").contains(str(j,"mode")),"收费方式不正确");
            String key=str(j,"mode").equals("费率")?"rate":"amount";
            required(j,key);
            check(num(j,key).signum()>=0,"费用参数不能为负");
            for(String k:List.of("signed","start","end"))date(j,k,false);
            check(str(j,"end").isEmpty()||str(j,"start").compareTo(str(j,"end"))<=0,"有效期倒置");
        }
        if(kind.equals("template")) {
            for(Object item:array(j,"stages")) {
                JSONObject stage=(JSONObject)item;
                int index=stage.getIntValue("node");
                check(index>=1&&index<=7&&stage.getIntValue("limit")>0&&stage.getIntValue("limit")<=365,"阶段配置不合法");
            }
            for(Object h:array(j,"holidays"))LocalDate.parse(h.toString());
            check(METHODS.contains(code),"未知采购方式");
            for(String k:List.of("days","publicDays","limit"))check(j.getIntValue(k)>0,"期限须大于零");
            for(Object slot:array(j,"required"))check(SLOTS.stream().anyMatch(l->l.contains(slot)),"未知材料类型");
        }
        if(kind.equals("template"))check(j.getIntValue("limit")<=365,"时限过长");
        String key=str(b,"id");
        int rev=1;
        JSONArray hist=new JSONArray();
        if(!key.isEmpty()) {
            JSONObject old=one(query("select body from tender_biz_master where kind=? and id=? for update",kind,key));
            check(old.getIntValue("rev")==b.getIntValue("rev"),"版本已变更");
            rev=old.getIntValue("rev")+1;
            hist=array(old,"history");
            old.remove("history");
            hist.add(old);
        }
        else key=id();
        j.put("id",key);
        j.put("rev",rev);
        j.put("history",hist);
        if(rev==1)sql.update("insert into tender_biz_master(id,kind,code,rev,body) values(?,?,?,?,?)",key,kind,code,rev,j.toJSONString());
        else sql.update("update tender_biz_master set code=?,rev=?,body=? where id=?",code,rev,j.toJSONString(),key);
        log(key,u,"master",kind+" V"+rev);
        return j;
    }
    JSONObject template(String method) {
        check(METHODS.contains(method),"未知采购方式");
        return query("select body from tender_biz_master where kind='template' and code=?",method).stream().findFirst().orElseGet(()->JSONObject.of("code",method,"rev",0,"noticeType",Set.of("谈判","直接采购").contains(method)?"邀请函":method+"公告","days",5,"publicDays",3,"limit",3,"required",JSONArray.of("采购文件定稿","公告凭证","开标一览表","签到表","评审报告","抽取记录")));
    }
    static String deadline(JSONObject config,int node) {
        int limit=config.getIntValue("limit");
        for(Object item:array(config,"stages")) {
            JSONObject stage=(JSONObject)item;
            if(stage.getIntValue("node")==node)limit=stage.getIntValue("limit");
        }
        check(limit>=1&&limit<=365,"节点时限范围1至365天");
        LocalDate d=LocalDate.now();
        while(limit>0) {
            d=d.plusDays(1);
            if(!array(config,"holidays").contains(d.toString()))limit--;
        }
        return d.toString();
    }
    JSONObject person(String id){var rows=sql.query("select id,realname from sys_user where id=? and status=1 and del_flag=0",(r,i)->JSONObject.of("id",r.getString(1),"name",r.getString(2)),id);check(rows.size()==1,"人员不存在、已冻结或已删除");return rows.get(0);}
    JSONObject department(String id){var rows=sql.query("select id,depart_name from sys_depart where id=? and coalesce(status,'1')='1' and del_flag='0'",(r,i)->JSONObject.of("id",r.getString(1),"name",r.getString(2)),id);check(rows.size()==1,"组织不存在或已停用");return rows.get(0);}
    public JSONArray choices(String kind,String owner){JSONArray out=new JSONArray();if(kind.equals("category"))return expert.directory(kind);check(Set.of("owner","contract").contains(kind),"未知选择项");for(JSONObject v:masters(kind))if(!kind.equals("contract")||owner.equals(str(v,"ownerId")))out.add(pick(v,"id code name ownerId"));return out;}
    static boolean member(JSONObject p,User u) {
        return u.id.equals(str(p,"manager"))||array(p,"helpers").contains(u.id);
    }
    static boolean visible(JSONObject p,User u) {
        return member(p,u)||u.supervise||u.approve&&p.getIntValue("node")==2||u.archive&&p.getIntValue("node")==7;
    }
    JSONObject read(String id,boolean lock) {
        return one(query("select body from tender_biz_project where id=?"+(lock?" for update":""),id));
    }
    public JSONObject project(String id,User u) {
        JSONObject p=read(id,false);
        check(visible(p,u),"无权查看项目");
        return p;
    }
    void persist(JSONObject p) {
        int v=p.getIntValue("rev");
        p.put("rev",v+1);
        check(sql.update("update tender_biz_project set rev=?,manager=?,body=? where id=? and rev=?",v+1,str(p,"manager"),p.toJSONString(),str(p,"id"),v)==1,"项目版本冲突");
    }
    public JSONObject create(JSONObject b,User u) {
        String mode=str(b,"action"),method=str(b,"method");
        JSONObject src=null;
        if(Set.of("copy","retry").contains(mode)) {
            src=read(required(b,"source"),true);
            check(member(src,u),"非项目成员");
            method=str(src,"method");
        }
        JSONObject cfg=src==null?template(method):obj(src,"config");
        String number;
        int round=1;
        if(mode.equals("retry")) {
            check(src!=null&&src.getJSONObject("n5").getBooleanValue("failed")&&src.getIntValue("node")>=6,"仅已登记流标结论可重采");
            number=str(src,"number");
            round=sql.queryForObject("select max(purchase) from tender_biz_project where project_no=?",Integer.class,number)+1;
            check(round==src.getIntValue("round")+1,"已存在后续采购");
        }
        else {
            Long seq=sql.queryForObject("select val from tender_biz_seq where id=1 for update",Long.class)+1;
            sql.update("update tender_biz_seq set val=? where id=1",seq);
            number="HX"+String.valueOf(LocalDate.now().getYear()).substring(2)+"-"+List.of("ZB","XB","TP","JJ","ZJ").get(METHODS.indexOf(method))+"-"+String.format("%04d",seq);
        }
        JSONObject p=JSONObject.of("id",id(),"number",number,"round",round,"method",method,"name",src==null?str(b,"name"):str(src,"name"),"manager",u.id,"node",1,"rev",1,"created",LocalDate.now().toString(),"config",cfg,"stageDue",deadline(cfg,1),"archive","未归档");
        for(int i=1;i<=6;i++)p.put("n"+i,new JSONObject());
        p.put("managerSnapshot",person(u.id));
        obj(p,"n2").putAll(JSONObject.of("status","草稿","type",str(cfg,"noticeType"),"days",cfg.get("days")));
        obj(p,"n6").put("days",cfg.get("publicDays"));
        sql.update("insert into tender_biz_project(id,project_no,purchase,manager,rev,body) values(?,?,?,?,?,?)",str(p,"id"),number,round,u.id,1,p.toJSONString());
        log(str(p,"id"),u,"create",mode);
        return p;
    }
    private static final String[] NODE_KEYS= {
        "","name ownerId contractId departmentId managerId helpers budget adjusted adjustmentReason due area specialty external","finalDate type media published days link invited","bids at place host","","date method participants winner price rank failed reason","start days media sent objection summary"
    };
    void patch(JSONObject p,JSONObject b) {
        int node=p.getIntValue("node");
        check(node<=6&&node!=4,"本节点不接受任意草稿");
        JSONObject n=obj(p,"n"+node);
        if(node==2&&!"草稿".equals(str(n,"status"))&&!"退回".equals(str(n,"status"))&&b.containsKey("finalDate"))check(str(b,"finalDate").equals(str(n,"finalDate")),"已送审定稿不可修改");
        n.putAll(pick(b,NODE_KEYS[node]));
        if(node==1) {
            if(n.containsKey("name"))p.put("name",n.get("name"));
        }
    }
    static BigDecimal fee(JSONObject p) {
        JSONObject c=obj(p,"contract"),n=obj(p,"n1");
        if(c==null)return BigDecimal.ZERO;
        return (str(c,"mode").equals("费率")?num(n,"budget").multiply(num(c,"rate")).movePointLeft(2):num(c,"amount")).setScale(2,RoundingMode.HALF_UP);
    }
    boolean has(String id,String slot) {
        return sql.queryForObject("select count(*) from tender_biz_material where project_id=? and slot_name=?",Integer.class,id,slot)>0;
    }
    private void advance(JSONObject p,User u) {
        String id=str(p,"id");
        int k=p.getIntValue("node");
        JSONObject n=obj(p,"n"+k);
        switch(k) {
            case 1-> {
                required(n,"name");
                if(!str(n,"specialty").isEmpty()){JSONObject match=expert.directory("category").stream().map(x->(JSONObject)x).filter(x->str(n,"specialty").equals(str(x,"id"))).findFirst().orElseThrow(()->new IllegalArgumentException("请选择有效专业"));n.put("specialtySnapshot",match);}
                JSONObject o=master("owner",required(n,"ownerId")),c=master("contract",required(n,"contractId"));
                check(str(c,"ownerId").equals(str(o,"id")),"合同不属于该业主");
                o.remove("history");
                c.remove("history");
                p.put("owner",o);
                p.put("contract",c);
                if(!str(n,"managerId").isEmpty()&&!str(n,"managerId").equals(str(p,"manager"))){check(u.id.equals(str(p,"manager")),"仅负责人可重新指派");p.put("managerSnapshot",person(str(n,"managerId")));check(permitted.test(str(n,"managerId"),"tender:business:edit"),"新负责人缺少项目办理权限");p.put("manager",n.get("managerId"));log(id,u,"handover",u.id+" → "+str(p,"manager"));}JSONArray helpers=array(n,"helpers"),snapshots=new JSONArray();Set<String> team=new HashSet<>(Set.of(str(p,"manager")));for(Object h:helpers){check(h instanceof String&&team.add(h.toString()),"配合人重复或与负责人相同");snapshots.add(person(h.toString()));}p.put("helpers",helpers);p.put("helperSnapshots",snapshots);
                if(!str(n,"departmentId").isBlank()){p.put("department",department(str(n,"departmentId")));check(sql.queryForObject("select count(*) from sys_user_depart where user_id=? and dep_id=?",Integer.class,str(p,"manager"),str(n,"departmentId"))>0,"承办部门须为负责人的有效所属部门");}
                Set<String> numbers=new HashSet<>();for(Object v:array(n,"external")){JSONObject ext=(JSONObject)v;String code=required(ext,"code");check(Set.of("交易平台","委托方","其他").contains(str(ext,"source"))&&numbers.add(str(ext,"source")+":"+code),"外部编号来源错误或重复");}
                date(n,"due",false);
                check(num(n,"budget").signum()>=0&&num(n,"adjusted").signum()>=0,"金额不能为负");
                p.put("fee",n.get("adjusted")==null?fee(p):num(n,"adjusted"));
            }
            case 2-> {
                check("已通过".equals(str(n,"status")),"定稿未通过审核");
                required(n,"media");
                LocalDateTime published=LocalDateTime.parse(required(n,"published"));
                check(!published.toLocalDate().isBefore(LocalDate.parse(str(n,"finalDate"))),"发布早于定稿");
                check(n.getIntValue("days")>0,"公告期无效");
                if("邀请函".equals(str(n,"type")))LocalDateTime.parse(required(n,"invited"));else n.remove("invited");
                if(!str(n,"link").isBlank()){java.net.URI link=java.net.URI.create(str(n,"link"));check(Set.of("https","http").contains(Objects.toString(link.getScheme(),""))&&link.getHost()!=null,"公告链接须为有效HTTP(S)网址");}
                check(has(id,"公告凭证")||!str(n,"link").isBlank(),"缺少公告截图或链接");
            }
            case 3-> {
                LocalDateTime at=LocalDateTime.parse(required(n,"at"));
                check(!at.isAfter(LocalDateTime.now(clock)),"尚未到实际开标时间，仅可暂存，不可确认开标");
                check(!at.isBefore(LocalDateTime.parse(str(obj(p,"n2"),"published"))),"开标早于公告");
                check(has(id,"开标一览表")&&has(id,"签到表"),"缺少开标材料");
                if(!n.containsKey("host"))n.put("host",u.id);if(!str(n,"host").isBlank())n.put("hostSnapshot",person(str(n,"host")));
                JSONArray bids=array(n,"bids"),part=new JSONArray();
                Set<String> names=new HashSet<>();
                check(!bids.isEmpty(),"缺少供应商");
                for(int i=0;i<bids.size();i++) {
                    JSONObject r=bids.getJSONObject(i);
                    r.put("name",required(r,"name"));check(names.add(str(r,"name")),"供应商重复");
                    check(r.get("bid") instanceof Boolean,"必须明确是否投标");
                    if(!str(r,"received").isEmpty())check(!LocalDateTime.parse(str(r,"received")).isAfter(at),"文件递交晚于开标");
                    if(r.getBooleanValue("bid")) {
                        required(r,"price");
                        check(num(r,"price").signum()>=0,"报价无效");
                        part.add(str(r,"name"));
                    }
                }
                obj(p,"n5").put("participants",part);
            }
            case 4-> {
                String eid=required(p,"expertId");
                JSONObject t=expert.evidence(eid,u.id,true,false);
                check("CONFIRMED".equals(str(t,"phase"))&&str(t,"project").equals(str(p,"number"))&&t.getIntValue("purchase")==p.getIntValue("round"),"未收到对应批次的确认名单");
                byte[] payload=t.toJSONString().getBytes(StandardCharsets.UTF_8);
                storeFile(id,4,"抽取记录","expert-evidence.json",payload,u);
                p.put("expertCount",t.getIntValue("experts"));
                p.put("expertRevision",t.get("rosterVersion"));
            }
            case 5-> {
                JSONObject panel=expert.view(required(p,"expertId"),u.id,true,false);check("CONFIRMED".equals(str(panel,"phase"))&&panel.getIntValue("rosterVersion")==p.getIntValue("expertRevision"),"评审前请完成补抽并同步最新确认名单");
                date(n,"date",true);
                check(!LocalDate.parse(str(n,"date")).isBefore(LocalDateTime.parse(str(obj(p,"n3"),"at")).toLocalDate()),"评审早于开标");
                check(Set.of("综合评估法","最低评标价法","谈判","询比评审").contains(str(n,"method")),"无效评标方法");
                check(has(id,"评审报告"),"缺少评审报告");
                Map<String,JSONObject> bidders=new HashMap<>();
                for(Object o:array(obj(p,"n3"),"bids")) {
                    JSONObject r=(JSONObject)o;
                    if(r.getBooleanValue("bid"))bidders.put(str(r,"name"),r);
                }
                JSONArray part=array(n,"participants"),rank=array(n,"rank");
                check(bidders.keySet().containsAll(part)&&new HashSet<>(part).size()==part.size(),"参评名单无效");
                check(rank.size()<=3&&part.containsAll(rank)&&new HashSet<>(rank).size()==rank.size(),"排名无效");
                if(n.getBooleanValue("failed")) {
                    required(n,"reason");
                    n.remove("winner");
                    n.remove("price");
                }
                else {
                    String w=required(n,"winner");
                    check(part.contains(w),"中标人未参评");
                    if(n.get("price")==null)n.put("price",bidders.get(w).get("price"));
                    check(num(n,"price").signum()>=0,"成交金额无效");
                }
                obj(p,"n6").put("media",obj(p,"n2").get("media"));
            }
            case 6-> {
                date(n,"start",true);
                date(n,"sent",false);
                check(str(n,"start").compareTo(str(obj(p,"n5"),"date"))>=0,"公示早于评审");
                check(n.getIntValue("days")>0,"公示期无效");
                if(n.getBooleanValue("objection"))required(n,"summary");else n.remove("summary");
                if(!str(n,"sent").isEmpty())check(str(n,"sent").compareTo(str(n,"start"))>=0,"发出日期早于公示");
            }
            default->throw new IllegalArgumentException("请通过归档办理");
        }
        if(k==6&&!obj(p,"n5").getBooleanValue("failed")){for(Object who:array(obj(p,"n5"),"participants")){String name=who.toString();String type=name.equals(str(obj(p,"n5"),"winner"))?"中标通知书":"未中标通知书";storeFile(id,6,type,type+".txt",letter(id,name,u).getBytes(StandardCharsets.UTF_8),u);}}
        p.put("node",k+1);
        p.put("stageDue",deadline(obj(p,"config"),k+1));
    }
    public JSONObject command(String id,String action,JSONObject b,User u) {
        JSONObject p=read(id,true);
        check(visible(p,u),"无权访问");
        check(b.getIntValue("rev")==p.getIntValue("rev"),"版本冲突，请刷新");
        int k=p.getIntValue("node");
        String state=str(p,"archive");
        boolean manager=u.id.equals(str(p,"manager"));
        if(!action.equals("retentionReview")&&!Set.of("deliver","receive").contains(action))check("未归档".equals(state),"档案已封存");
        if(!Set.of("approve","reject","receive").contains(action))check(member(p,u),"仅项目成员办理");
        switch(action) {
            case "save","advance"-> {
                check("未归档".equals(state),"卷宗已锁定");
                if(k!=4)patch(p,b);
                if(action.equals("advance"))advance(p,u);
            }
            case "transfer"-> {
                check(manager&&state.equals("未归档"),"不可变更负责人");
                
                String next=required(b,"manager");
                check(next.length()<=100&&!next.equals(u.id),"负责人无效");
                JSONObject selected=person(next);check(permitted.test(next,"tender:business:edit"),"接手人缺少项目办理权限");if(k==4&&!str(p,"expertId").isBlank())check(permitted.test(next,"tender:expert:apply"),"接手人不能办理关联专家申请");if(p.containsKey("department")){String dep=str(b,"departmentId");if(dep.isEmpty())dep=str(obj(p,"department"),"id");if(sql.queryForObject("select count(*) from sys_user_depart where user_id=? and dep_id=?",Integer.class,next,dep)==0&&str(b,"departmentId").isBlank()){var deps=sql.queryForList("select d.id from sys_depart d join sys_user_depart ud on ud.dep_id=d.id where ud.user_id=? and coalesce(d.status,'1')='1' and d.del_flag='0'",String.class,next);check(deps.size()==1,"请指定新负责人的承办部门");dep=deps.get(0);}check(sql.queryForObject("select count(*) from sys_user_depart where user_id=? and dep_id=?",Integer.class,next,dep)>0,"新负责人不属于所选承办部门");p.put("department",department(dep));}if(!str(p,"expertId").isBlank())expert.handover(str(p,"expertId"),id,str(p,"manager"),next);p.put("managerSnapshot",selected);p.put("manager",next);array(p,"helpers").remove(next);array(p,"helperSnapshots").removeIf(h->next.equals(str((JSONObject)h,"id")));
                log(id,u,"handover",u.id+" → "+next);
            }
            case "submitReview"-> {
                check(k==2,"非定稿阶段");
                JSONObject n=obj(p,"n2");
                check(Set.of("草稿","退回").contains(str(n,"status")),"已提交");
                patch(p,b);
                date(n,"finalDate",true);
                check(has(id,"采购文件定稿"),"缺少定稿");
                String reviewer=str(b,"reviewerId");if(!reviewer.isBlank()){JSONObject selected=person(reviewer);check(permitted.test(reviewer,"tender:business:approve"),"指定用户没有审核权限");n.put("assignedReviewer",selected);}else n.remove("assignedReviewer");
                n.put("status","待审核");
                n.put("reviewVersion",sql.queryForObject("select max(version_no) from tender_biz_material where project_id=? and slot_name='采购文件定稿'",Integer.class,id));
            }
            case "approve","reject"-> {
                JSONObject n=obj(p,"n2");
                check(k==2&&u.approve&&"待审核".equals(str(n,"status")),"无权审核或版本已处理");
                check(!n.containsKey("assignedReviewer")||u.id.equals(str(obj(n,"assignedReviewer"),"id")),"不是本次定稿的指定审核人");
                String reason=action.equals("reject")?required(b,"reason"):str(b,"reason");
                check(reason.length()<=500,"审核意见过长");
                n.put("status",action.equals("approve")?"已通过":"退回");
                n.put("reviewer",u.id);
                n.put("reviewedAt",LocalDateTime.now().toString());
                n.put("reason",reason);
                log(id,u,"review","V"+n.get("reviewVersion")+" "+str(n,"status")+" "+reason);
            }
            case "expert"-> {
                check(k==4&&manager,"非本项目负责人或不在申请节点");if(!str(p,"expertId").isEmpty()){String previous=str(p,"expertId");check("CANCELLED".equals(str(expert.view(previous,u.id,true,false),"phase")),"已有有效申请");JSONArray prior=array(p,"priorExpertIds");prior.add(previous);p.put("priorExpertIds",prior);}
                JSONObject req=pick(b,"start end total experts owners avoid groups");
                if(!str(req,"start").isEmpty())check(!LocalDateTime.parse(str(req,"start")).isBefore(LocalDateTime.parse(str(obj(p,"n3"),"at"))),"评审开始时间早于开标");
                req.put("project",str(p,"number"));
                req.put("purchase",p.get("round"));
                req.put("owner",obj(p,"owner").get("name"));
                for(Object item:array(req,"groups")){JSONObject group=(JSONObject)item;if(str(group,"region").isEmpty())group.put("region",str(obj(p,"n1"),"area"));}
                String taskId=expert.linkedDraft(req,u.id,id);
                p.put("expertId",taskId);
                expert.command(taskId,"open",JSONObject.of("requestId","project-open-"+id),u.id);
            }
            case "seal"-> {
                check(k==7&&manager&&state.equals("未归档"),"不可封存");
                if(!str(p,"expertId").isEmpty()) {
                    expert.sealForProject(str(p,"expertId"),id,p.getIntValue("expertRevision"),u.id);
                }
                JSONArray manifest=manifest(p);
                for(Object o:manifest) {
                    JSONObject m=(JSONObject)o;
                    check(!m.getBooleanValue("required")||m.getBooleanValue("present"),"缺件："+str(m,"name"));
                }
                for(JSONObject f:files(id,u))verifiedBytes(id,str(f,"id"));
                p.put("manifest",manifest);
                p.put("archive","已封存");
                p.put("sealedAt",LocalDate.now().toString());
                int years=obj(p,"config").getIntValue("retentionYears");
                if(years>0&&years<=100)p.put("retentionUntil",LocalDate.now().plusYears(years).toString());
            }
            case "refreshExpert"-> {
                check(k>=5&&manager&&state.equals("未归档"),"不可更新抽取凭据");
                JSONObject t=expert.evidence(required(p,"expertId"),u.id,true,false);
                check("CONFIRMED".equals(str(t,"phase")),"名单尚未重新确认");
                storeFile(id,4,"抽取记录","expert-evidence.json",t.toJSONString().getBytes(StandardCharsets.UTF_8),u);
                p.put("expertRevision",t.get("rosterVersion"));
            }
            case "deliver"-> {
                check(manager&&state.equals("已封存"),"不可移交");
                p.put("receiverSnapshot",person(required(b,"receiver")));check(permitted.test(str(b,"receiver"),"tender:business:archive"),"所选用户没有档案接收权限");p.put("receiver",str(b,"receiver"));
                p.put("archive","待接收");
            }
            case "retentionReview"-> {
                check(manager&&state.equals("已接收"),"仅可评估已接收档案");
                p.put("retentionReview",required(b,"note"));
            }
            case "receive"-> {
                check(u.archive&&state.equals("待接收")&&u.id.equals(str(p,"receiver")),"不是指定接收人");
                p.put("archive","已接收");
            }
            default->throw new IllegalArgumentException("未知动作");
        }
        log(id,u,action,"节点 "+k);
        persist(p);
        return p;
    }
    static String sha(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        }
        catch(Exception e) {
            throw new IllegalStateException(e);
        }
    }
    String storeFile(String id,int node,String slot,String filename,byte[] data,User u) {
        check(data.length>0&&data.length<=4*1024*1024,"单文件限制4 MiB");
        int v=sql.queryForObject("select coalesce(max(version_no),0)+1 from tender_biz_material where project_id=? and slot_name=?",Integer.class,id,slot);
        String fid=id();
        sql.update("insert into tender_biz_material(id,project_id,node_no,slot_name,filename,version_no,digest,content,author) values(?,?,?,?,?,?,?,?,?)",fid,id,node,slot,filename,v,sha(data),data,u.id);
        log(id,u,"file",slot+" V"+v);
        return fid;
    }
    public String upload(String id,String slot,String filename,byte[] data,User u) {
        JSONObject p=read(id,true);
        check(member(p,u)&&"未归档".equals(str(p,"archive")),"无权修改材料");
        int k=0;
        for(int i=1;i<SLOTS.size();i++)if(SLOTS.get(i).contains(slot))k=i;
        check(k>0&&k!=4&&k<=p.getIntValue("node"),"不允许该节点材料");
        if(k<p.getIntValue("node")&&Set.of("开标一览表","签到表","评审报告").contains(slot)&&has(id,slot))throw new IllegalArgumentException("已确认节点的关键凭证不可替换");
        if(slot.equals("采购文件定稿"))check(Set.of("草稿","退回").contains(str(obj(p,"n2"),"status")),"已送审定稿不可覆盖");
        check(filename!=null&&!filename.isBlank()&&filename.length()<=150&&!filename.matches(".*[/\\\\\\p{Cntrl}].*"),"文件名无效");
        return storeFile(id,k,slot,filename,data,u);
    }
    public List<JSONObject> files(String id,User u) {
        project(id,u);
        return sql.query("select id,slot_name,filename,version_no,digest,author,formed from tender_biz_material where project_id=? order by node_no,slot_name,version_no",(r,i)->JSONObject.of("id",r.getString(1),"name",r.getString(2),"filename",r.getString(3),"version",r.getInt(4),"digest",r.getString(5),"author",r.getString(6),"formed",r.getTimestamp(7).toString()),id);
    }
    JSONArray manifest(JSONObject p) {
        JSONArray out=new JSONArray();
        for(int i=1;i<SLOTS.size();i++)for(String s:SLOTS.get(i))out.add(JSONObject.of("name",s,"node",i,"required",array(obj(p,"config"),"required").contains(s),"present",has(str(p,"id"),s)||s.equals("公告凭证")&&!str(obj(p,"n2"),"link").isBlank()));
        return out;
    }
    public JSONArray checklist(String id,User u) {
        return manifest(project(id,u));
    }
    private byte[] verifiedBytes(String id,String fid) {
        byte[] bytes=sql.queryForObject("select content from tender_biz_material where project_id=? and id=?",byte[].class,id,fid);
        String digest=sql.queryForObject("select digest from tender_biz_material where project_id=? and id=?",String.class,id,fid);
        check(sha(bytes).equals(digest),"材料摘要不匹配");
        return bytes;
    }
    public byte[] file(String id,String fid,User u) {
        project(id,u);
        byte[] data=verifiedBytes(id,fid);
        log(id,u,"download",fid);
        return data;
    }
    public byte[] pack(String id,User u) {
        JSONObject p=project(id,u);
        check(!str(p,"archive").equals("未归档"),"未封存");
        var list=files(id,u);
        Long size=sql.queryForObject("select coalesce(sum(octet_length(content)),0) from tender_biz_material where project_id=?",Long.class,id);
        check(size<=32L*1024*1024,"试点整卷下载上限32 MiB");
        try {
            var bytes=new ByteArrayOutputStream();
            try(var zip=new ZipOutputStream(bytes)) {
                zip.putNextEntry(new ZipEntry("manifest.json"));
                zip.write(JSONObject.of("project",p,"files",list,"history",history(id,u)).toJSONString().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                for(JSONObject f:list) {
                    zip.putNextEntry(new ZipEntry(str(f,"id")+"-"+str(f,"filename")));
                    zip.write(file(id,str(f,"id"),u));
                    zip.closeEntry();
                }
            }
            log(id,u,"archive_export","整卷");
            return bytes.toByteArray();
        }
        catch(IOException e) {
            throw new IllegalStateException(e);
        }
    }
    public JSONArray archiveSearch(User u,JSONObject filter) {
        JSONArray out=new JSONArray();
        String slot=str(filter,"slot");
        for(Object x:ledger(u,str(filter,"q"),str(filter,"method"),str(filter,"manager"),str(filter,"from"),str(filter,"to"))) {
            JSONObject r=(JSONObject)x;
            if(!str(filter,"status").isEmpty()&&!str(filter,"status").equals(str(r,"archive")))continue;
            if(r.getIntValue("node")!=7)continue;
            List<JSONObject> hits=files(str(r,"id"),u).stream().filter(f->slot.isEmpty()||str(f,"name").contains(slot)).toList();
            if(!slot.isEmpty()&&hits.isEmpty())continue;
            r.put("materials",hits);
            out.add(r);
        }
        return out;
    }
    public JSONObject browse(String id,User u) {
        JSONObject p=project(id,u);
        log(id,u,"consult","项目/卷宗在线查阅");
        return p;
    }
    public String letter(String id,String name,User u) {
        JSONObject p=project(id,u),n=obj(p,"n5");
        check(p.getIntValue("node")>=6&&!n.getBooleanValue("failed")&&array(n,"participants").contains(name),"无通知对象");
        boolean won=name.equals(str(n,"winner"));
        log(id,u,"letter",won?"中标":"未中标");
        return name+"：\n"+str(p,"name")+"（"+str(p,"number")+"，第"+p.getIntValue("round")+"次）评审结果："+(won?"中标，成交价 "+num(n,"price"):"未中标")+"。\n招标人："+str(obj(p,"owner"),"name")+"\n发出日期："+str(obj(p,"n6"),"sent");
    }
    public List<Map<String,Object>> history(String id,User u) {
        project(id,u);
        return sql.queryForList("select actor,action_name,detail,formed from tender_biz_log where entity_id=? order by formed,id",id);
    }
    public JSONArray ledger(User u,String q,String method,String manager,String from,String to) {
        JSONArray out=new JSONArray();
        for(JSONObject p:query("select body from tender_biz_project order by project_no,purchase")) {
            if(!visible(p,u))continue;
            String owner=p.getJSONObject("owner")==null?"":str(obj(p,"owner"),"name");
            if(!method.isBlank()&&!method.equals(str(p,"method"))||!manager.isBlank()&&!manager.equals(str(p,"manager"))||!from.isBlank()&&str(p,"created").compareTo(from)<0||!to.isBlank()&&str(p,"created").compareTo(to)>0||!(str(p,"name")+str(p,"number")+owner+array(obj(p,"n1"),"external")).contains(q))continue;
            JSONObject r=pick(p,"id name number round method node manager rev archive created stageDue expertCount sealedAt retentionUntil");
            r.put("ownerName",owner);
            r.put("ownerId",str(obj(p,"n1"),"ownerId"));
            r.put("contractId",str(obj(p,"n1"),"contractId"));
            r.put("fee",obj(p,"n5").getBooleanValue("failed")?0:num(p,"fee"));
            r.put("bidders",array(obj(p,"n3"),"bids").size());
            r.put("approval",str(obj(p,"n2"),"status"));
            r.put("due",str(obj(p,"n1"),"due"));
            out.add(r);
        }
        return out;
    }
    public JSONObject report(User u,JSONObject filter) {
        JSONArray rows=ledger(u,str(filter,"q"),str(filter,"method"),str(filter,"manager"),str(filter,"from"),str(filter,"to"));
        JSONObject owners=new JSONObject(),distribution=new JSONObject(),progress=new JSONObject(),months=new JSONObject();
        Set<String> projects=new HashSet<>();
        int suppliers=0,experts=0;
        BigDecimal sum=BigDecimal.ZERO;
        for(Object x:rows) {
            JSONObject r=(JSONObject)x;
            String number=str(r,"number");
            projects.add(number);
            experts+=r.getIntValue("expertCount");
            suppliers+=r.getIntValue("bidders");
            BigDecimal amount=num(r,"fee");
            sum=sum.add(amount);
            String method=str(r,"method"),node=str(r,"node"),month=str(r,"created").substring(0,7);
            distribution.put(method,distribution.getIntValue(method)+1);
            progress.put(node,progress.getIntValue(node)+1);
            months.put(month,months.getIntValue(month)+1);
            String oid=str(r,"ownerId"),cid=str(r,"contractId");
            if(!owners.containsKey(oid))owners.put(oid,JSONObject.of("ownerId",oid,"name",str(r,"ownerName"),"sum",0,"contracts",new JSONObject()));
            JSONObject group=obj(owners,oid),contracts=obj(group,"contracts");
            group.put("sum",num(group,"sum").add(amount));
            if(!contracts.containsKey(cid))contracts.put(cid,JSONObject.of("sum",0,"projects",new JSONArray()));
            JSONObject contract=obj(contracts,cid);
            contract.put("sum",num(contract,"sum").add(amount));
            array(contract,"projects").add(r);
        }
        return JSONObject.of("rows",rows,"projects",projects.size(),"purchases",rows.size(),"suppliers",suppliers,"confirmedExperts",experts,"receivable",sum,"owners",owners,"byMethod",distribution,"byNode",progress,"byMonth",months);
    }
    public JSONArray todo(User u) {
        JSONArray result=new JSONArray();
        LocalDate today=LocalDate.now();
        for(Object item:ledger(u,"","","","","")) {
            JSONObject r=(JSONObject)item;
            if("已接收".equals(str(r,"archive")))continue;
            boolean mine=u.id.equals(str(r,"manager"))||u.approve&&"待审核".equals(str(r,"approval"));
            JSONObject p=project(str(r,"id"),u);
            if(u.approve&&"待审核".equals(str(r,"approval"))&&!member(p,u)&&obj(p,"n2").containsKey("assignedReviewer"))mine=u.id.equals(str(obj(obj(p,"n2"),"assignedReviewer"),"id"));
            mine|=u.archive&&u.id.equals(str(p,"receiver"))&&"待接收".equals(str(p,"archive"));
            if(!mine)continue;
            LocalDate deadline=LocalDate.parse(str(r,"stageDue"));
            r.put("overdue",deadline.isBefore(today));
            r.put("nextThreeDays",!deadline.isBefore(today)&&!deadline.isAfter(today.plusDays(2)));
            result.add(r);
        }
        return result;
    }
    public void favorite(JSONObject b,User u) {
        String label=required(b,"label");
        check(label.length()<=100,"名称过长");
        sql.update("insert into tender_biz_favorite(id,actor,label,body) values(?,?,?,?)",id(),u.id,label,pick(b,"q method manager from to").toJSONString());
    }
    public List<Map<String,Object>> favorites(User u) {
        return sql.queryForList("select id,label,body from tender_biz_favorite where actor=? order by label",u.id);
    }
    public void rate(String id,String note,User u) {
        master("owner",id);
        check(!note.isBlank()&&note.length()<=1000,"评价须为1–1000字");
        sql.update("insert into tender_biz_evaluation(id,owner_id,actor,note) values(?,?,?,?)",id(),id,u.id,note);
    }
    public JSONObject profile(String id,User u) {
        JSONObject o=master("owner",id);
        JSONArray jobs=new JSONArray();
        for(Object x:ledger(u,"","","","",""))if(id.equals(str((JSONObject)x,"ownerId")))jobs.add(x);
        return JSONObject.of("owner",o,"projects",jobs,"ratings",sql.queryForList("select actor,note,formed from tender_biz_evaluation where owner_id=? order by formed",id));
    }
    public String export(User u,JSONObject filter) {
        var rows=report(u,filter).getJSONArray("rows");
        StringBuilder csv=new StringBuilder("项目编号,采购次数,项目名称,业主,采购方式,负责人,应收费用").append(System.lineSeparator());
        for(Object o:rows) {
            var r=(JSONObject)o;
            StringJoiner line=new StringJoiner(",");
            for(String key:List.of("number","round","name","ownerName","method","manager","fee")) {
                String v=str(r,key).replace((char)13,' ').replace((char)10,' ');
                if(v.matches("^[=+@-].*"))v="'"+v;
                line.add((char)34+v.replace(
                String.valueOf((char)34),String.valueOf((char)34).repeat(2))+(char)34);
            }
            csv.append(line).append(System.lineSeparator());
        }
        log("REPORT",u,"export","行数 "+rows.size());
        return csv.toString();
    }
}
