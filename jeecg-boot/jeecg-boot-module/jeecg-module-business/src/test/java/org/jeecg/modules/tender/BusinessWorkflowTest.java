package org.jeecg.modules.tender;
import com.alibaba.fastjson2.*;
import org.jeecg.modules.expert.ExpertWorkflow;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import javax.sql.DataSource;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;
class BusinessWorkflowTest {
    @Configuration @EnableTransactionManagement(proxyTargetClass=true) static class Config {
        @Bean DataSource dataSource() {
            String port=System.getenv("EXPERT_ISOLATED_MYSQL_PORT");
            if(port!=null) {
                if(!port.matches("[0-9]{4,5}"))throw new IllegalArgumentException();
                return new DriverManagerDataSource("jdbc:mysql://127.0.0.1:"+port+"/biz_test_"+UUID.randomUUID().toString().replace("-","")+"?createDatabaseIfNotExist=true&allowPublicKeyRetrieval=true&useSSL=false&serverTimezone=UTC","root",System.getenv("EXPERT_ISOLATED_MYSQL_PASSWORD"));
            }
            return new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","sa","");
        }
        @Bean JdbcTemplate jdbc(DataSource ds) {
            return new JdbcTemplate(ds);
        }
        @Bean DataSourceTransactionManager transactionManager(DataSource ds) {
            return new DataSourceTransactionManager(ds);
        }
        @Bean ExpertWorkflow expert(JdbcTemplate j) {
            return new ExpertWorkflow(j);
        }
        @Bean BusinessWorkflow service(JdbcTemplate j,ExpertWorkflow e) {
            return new BusinessWorkflow(j,e,java.time.Clock.fixed(java.time.Instant.parse("2027-02-01T00:00:00Z"),java.time.ZoneId.of("Asia/Shanghai")),(id,code)->switch(code){case "tender:business:archive"->id.equals("档案岗");case "tender:business:approve"->id.equals("审核岗");default->List.of("甲","乙","HTTP甲").contains(id);});
        }
    }
    AnnotationConfigApplicationContext ctx;
    BusinessWorkflow s;
    ExpertWorkflow e;
    JSONObject p,o,c;
    String id,eid;
    final BusinessWorkflow.User m=new BusinessWorkflow.User("甲",false,false,false),aud=new BusinessWorkflow.User("审核岗",false,true,false),arch=new BusinessWorkflow.User("档案岗",false,false,true),other=new BusinessWorkflow.User("乙",false,false,false);
    static JSONObject j(Object...v) {
        JSONObject b=new JSONObject();
        for(int i=0;i<v.length;i+=2)b.put((String)v[i],v[i+1]);
        return b;
    }
    @BeforeEach void init() {
        ctx=new AnnotationConfigApplicationContext(Config.class);
        String root="../../jeecg-module-system/jeecg-system-start/src/main/resources/flyway/sql/mysql/";
        new ResourceDatabasePopulator(new FileSystemResource(root+"V3.9.6_2__expert_workflow.sql"),new FileSystemResource(root+"V3.9.6_3__tender_business.sql")).execute(ctx.getBean(DataSource.class));
        JdbcTemplate fixtures=ctx.getBean(JdbcTemplate.class);
        fixtures.execute("create table sys_user(id varchar(32) primary key,realname varchar(100),status int,del_flag int)");
        fixtures.execute("create table sys_depart(id varchar(32) primary key,depart_name varchar(100),status varchar(1),del_flag varchar(1))");
        fixtures.execute("create table sys_user_depart(user_id varchar(32),dep_id varchar(32))");
        for(String user:List.of("甲","乙","审核岗","档案岗","HTTP甲","助理"))fixtures.update("insert into sys_user values(?,?,1,0)",user,"显示名"+user);
        fixtures.update("insert into sys_user values('停用','显示名停用',2,0),('已删','显示名已删',1,1)");
        fixtures.update("insert into sys_depart values('D1','采购一部','1','0'),('D2','采购二部','1','0'),('D3','停用部门','0','0')");
        fixtures.update("insert into sys_user_depart values('甲','D1'),('乙','D2')");
        s=ctx.getBean(BusinessWorkflow.class);
        e=ctx.getBean(ExpertWorkflow.class);
        o=s.saveMaster("owner",j("code","YZ01","name","合成业主"),m);
        c=s.saveMaster("contract",j("code","HT01","ownerId",o.get("id"),"kind","年度开口","mode","费率","rate",2),m);
        p=s.create(j("name","测试项目","method","招标"),m);
        id=p.getString("id");
    }
    @AfterEach void close() {
        ctx.close();
    }
    void cmd(String a,JSONObject b,BusinessWorkflow.User who) {
        b.put("rev",p.get("rev"));
        p=s.command(id,a,b,who);
    }
    void advance(JSONObject b) {
        cmd("advance",b,m);
    }
    void file(String slot) {
        s.upload(id,slot,slot+".txt",("测试材料："+slot).getBytes(StandardCharsets.UTF_8),m);
    }
    void n1() {
        String specialty=e.saveMaster("category",j("name","采购工程","library","采购库","code","PUR","active",true),m.id()).getString("id");
        advance(j("name","测试项目","ownerId",o.get("id"),"contractId",c.get("id"),"budget",100000,"area","天津","specialty",specialty,"departmentId","D1","helpers",JSONArray.of("助理")));
    }
    void n2() {
        file("采购文件定稿");
        cmd("submitReview",j("finalDate","2027-01-01"),m);
        assertThrows(IllegalArgumentException.class,()->cmd("approve",j(),m));
        cmd("reject",j("reason","请补充条款"),aud);
        file("采购文件定稿");
        cmd("submitReview",j("finalDate","2027-01-02"),m);
        cmd("approve",j(),aud);
        advance(j("published","2027-01-03T10:00","media","公司渠道","link","https://example.invalid/notice/1","invited","2027-01-03T11:00"));
    }
    void n3() {
        file("开标一览表");
        file("签到表");
        advance(j("at","2027-01-10T09:00","bids",JSONArray.of(j("name","模拟甲","bid",true,"price",10000),j("name","模拟乙","bid",true,"price",11000),j("name","未投标丙","bid",false))));
    }
    void x(String a,JSONObject b,String who) {
        b.put("requestId",UUID.randomUUID().toString());
        e.command(eid,a,b,who);
    }
    void n4() {
        String cat=e.saveMaster("category",j("name","工程","code","GC","library","模拟库","active",true),m.id()).getString("id"),rule=e.saveMaster("rule",j("name","规则","ratio",1,"banBad",true),m.id()).getString("id");
        for(int i=0;i<4;i++)e.saveMaster("expert",j("name","合成专家"+i,"unit","公司"+i,"phone","13900000001","active",true,"regions",JSONArray.of("天津"),"categories",JSONArray.of(cat)),m.id());
        cmd("expert",j("total",5,"owners",1,"experts",4,"start","2027-01-11T10:00","groups",JSONArray.of(j("count",4,"category",cat,"region","天津"))),m);
        eid=p.getString("expertId");
        assertThrows(IllegalArgumentException.class,()->advance(j()));
        x("submit",j(),m.id());
        x("draw",j("ruleId",rule),"专家岗");
        for(int i=1;i<=4;i++)x("call",j("alias","C"+i,"result","YES"),"通道");
        x("return",j(),"专家岗");
        x("confirm",j(),m.id());
        advance(j());
    }
    @org.junit.jupiter.params.ParameterizedTest(name="七节点真实跨模块样卷：{0}")
    @org.junit.jupiter.params.provider.ValueSource(strings={"招标","谈判","询比","竞价","直接采购"})
    void completeLifecycle(String method)throws Exception {
        p=s.create(j("method",method),m);id=p.getString("id");n1();
        n2();
        n3();
        n4();
        file("评审报告");
        assertThrows(IllegalArgumentException.class,()->advance(j("date","2027-01-12","method","询比评审","winner","未投标丙")));
        advance(j("date","2027-01-12","method","综合评估法","winner","模拟甲","rank",JSONArray.of("模拟甲","模拟乙")));
        assertEquals(10000,p.getJSONObject("n5").getIntValue("price"));
        assertTrue(s.letter(id,"模拟乙",m).contains("未中标"));
        assertThrows(IllegalArgumentException.class,()->s.letter(id,"未投标丙",m));
        advance(j("start","2027-01-14","sent","2027-01-18","objection",true,"summary","测试异议"));
        cmd("seal",j(),m);
        assertThrows(IllegalArgumentException.class,()->file("回执"));
        assertThrows(IllegalArgumentException.class,()->cmd("deliver",j("receiver","助理"),m));cmd("deliver",j("receiver",arch.id()),m);
        assertThrows(IllegalArgumentException.class,()->cmd("receive",j(),other));
        cmd("receive",j(),arch);
        assertEquals("已接收",p.getString("archive"));
        assertEquals(1,s.archiveSearch(m,j("slot","评审报告")).size());
        assertEquals(0,s.archiveSearch(other,j()).size());
        cmd("retentionReview",j("note","保留原档，下期复核"),m);
        assertEquals("保留原档，下期复核",p.get("retentionReview"));
        byte[] zip=s.pack(id,m);
        int files=0;
        try(var in=new ZipInputStream(new ByteArrayInputStream(zip))) {
            while(in.getNextEntry()!=null) {
                assertTrue(in.readAllBytes().length>0);
                files++;
            }
        }
        assertEquals(s.files(id,m).size()+1,files);
        JSONObject report=s.report(m,j());
        assertEquals(2000,report.getIntValue("receivable"));
        assertEquals(4,report.getIntValue("confirmedExperts"));
        assertEquals(3,report.getIntValue("suppliers"));
        assertTrue(s.export(m,j()).contains("测试项目"));
        assertEquals(0,s.report(other,j()).getIntValue("projects"));
    }
    @Test void failedRoundAndCopy() {
        n1();
        n2();
        n3();
        n4();
        file("评审报告");
        advance(j("date","2027-01-12","method","综合评估法","failed",true,"reason","有效报价不足"));
        JSONObject retry=s.create(j("action","retry","source",id),m),copy=s.create(j("action","copy","source",id),m);
        assertEquals(p.get("number"),retry.get("number"));
        assertEquals(2,retry.getIntValue("round"));
        assertNotEquals(p.get("number"),copy.get("number"));
        assertTrue(s.files(retry.getString("id"),m).isEmpty());
        assertThrows(IllegalArgumentException.class,()->s.create(j("action","retry","source",id),m));
        assertEquals(0,s.report(m,j()).getIntValue("receivable"));
    }
    @Test void mastersPermissionsHistory() {
        n1();
        o.put("name","合成业主新名称");
        o=s.saveMaster("owner",o,m);
        assertEquals("合成业主",p.getJSONObject("owner").getString("name"));
        s.rate(o.getString("id"),"配合良好",m);
        assertEquals(1,s.profile(o.getString("id"),m).getJSONArray("ratings").size());
        s.favorite(j("label","我的招标","method","招标"),m);
        assertEquals(1,s.favorites(m).size());
        assertTrue(s.favorites(other).isEmpty());
        int rev=p.getIntValue("rev");
        cmd("transfer",j("manager",other.id()),m);
        assertThrows(IllegalArgumentException.class,()->s.project(id,m));
        assertThrows(IllegalArgumentException.class,()->s.command(id,"save",j("rev",rev),other));
        assertTrue(s.history(id,other).size()>=3);
    }
    @Test void missingMaterialAndTemplateSnapshot() {
        JSONObject t=s.saveMaster("template",j("code","招标","days",3,"publicDays",2,"limit",4,"required",JSONArray.of("公示凭证")),m);
        p=s.create(j("method","招标"),m);
        id=p.getString("id");
        t.put("days",7);
        s.saveMaster("template",t,m);
        assertEquals(3,p.getJSONObject("config").getIntValue("days"));
        n1();
        n2();
        n3();
        n4();
        file("评审报告");
        advance(j("date","2027-01-12","method","询比评审","winner","模拟甲"));
        advance(j("start","2027-01-13"));
        assertThrows(IllegalArgumentException.class,()->cmd("seal",j(),m));
        file("公示凭证");
        cmd("seal",j(),m);
        assertEquals("已封存",p.get("archive"));
    }
    @Test void deadlineAndLateDraft() {
        var cfg=j("limit",2,"stages",JSONArray.of(j("node",2,"limit",1)),"holidays",JSONArray.of(java.time.LocalDate.now().plusDays(1).toString()));
        assertEquals(java.time.LocalDate.now().plusDays(2).toString(),BusinessWorkflow.deadline(cfg,2));
        cmd("save",j("name","暂存空资料"),m);
        assertThrows(IllegalArgumentException.class,()->advance(j()));
        assertEquals(1,s.project(id,m).getIntValue("node"));
        assertEquals(1,s.todo(m).size());
    }
    @Test void personnelAndExternalBoundaries(){JSONObject form=j("name","外部供应商不是内部部门","ownerId",o.get("id"),"contractId",c.get("id"));for(String invalid:List.of("不存在","已删","停用","显示名甲")){form.put("helpers",JSONArray.of(invalid));assertThrows(IllegalArgumentException.class,()->advance(form));}form.put("helpers",JSONArray.of("助理","助理"));assertThrows(IllegalArgumentException.class,()->advance(form));form.put("helpers",JSONArray.of("助理"));for(String dept:List.of("D2","D3","不存在")){form.put("departmentId",dept);assertThrows(IllegalArgumentException.class,()->advance(form));}form.put("departmentId","D1");form.put("external",JSONArray.of(j("source","委托方","code","W-1"),j("source","委托方","code","W-1")));assertThrows(IllegalArgumentException.class,()->advance(form));form.getJSONArray("external").remove(1);advance(form);assertEquals("采购一部",p.getJSONObject("department").getString("name"));assertEquals("显示名助理",p.getJSONArray("helperSnapshots").getJSONObject(0).getString("name"));assertThrows(IllegalArgumentException.class,()->cmd("transfer",j("manager","停用"),m));n2();file("开标一览表");file("签到表");var opening=j("at","2027-01-10T09:00","host","外部联系人","bids",JSONArray.of(j("name","模拟供应商","bid",true,"price",1)));assertThrows(IllegalArgumentException.class,()->advance(opening));opening.put("host","乙");advance(opening);assertEquals("显示名乙",p.getJSONObject("n3").getJSONObject("hostSnapshot").getString("name"));}
    @Test void cancelledTaskAndLiveHandover(){n1();n2();n3();cmd("expert",j(),m);eid=p.getString("expertId");assertThrows(IllegalArgumentException.class,()->x("edit",j("purchase",9),m.id()));x("cancel",j(),m.id());String old=eid;cmd("expert",j(),m);eid=p.getString("expertId");assertNotEquals(old,eid);assertTrue(p.getJSONArray("priorExpertIds").contains(old));cmd("transfer",j("manager","乙"),m);assertThrows(IllegalArgumentException.class,()->e.view(eid,"甲",false,false));assertEquals("乙",e.view(eid,"乙",false,false).getString("manager"));assertThrows(IllegalArgumentException.class,()->x("cancel",j(),"甲"));x("cancel",j(),"乙");}
    @Test void leaveBetweenConfirmationAndReview(){n1();n2();n3();n4();file("评审报告");String token=e.issueDemoCode(eid,"C1","测试通道");x("leave",j("alias","C1","code",token,"reason","生病"),"测试通道");assertThrows(IllegalArgumentException.class,()->advance(j("date","2027-01-12","method","综合评估法","winner","模拟甲")));assertEquals(5,s.project(id,m).getIntValue("node"));JSONObject task=e.view(eid,m.id(),false,false);String category=task.getJSONArray("groups").getJSONObject(0).getString("category");e.saveMaster("expert",j("name","补抽人员","unit","外部单位","phone","13900000002","active",true,"regions",JSONArray.of("天津"),"categories",JSONArray.of(category)),m.id());x("draw",j(),"抽取岗");x("call",j("alias","C5","result","YES"),"通道");x("return",j(),"抽取岗");x("confirm",j(),m.id());cmd("refreshExpert",j(),m);advance(j("date","2027-01-12","method","综合评估法","winner","模拟甲"));advance(j("start","2027-01-13"));cmd("seal",j(),m);assertThrows(IllegalArgumentException.class,()->x("leave",j("alias","C5","code","000000","reason","过期事件"),"测试通道"));assertThrows(IllegalArgumentException.class,()->cmd("deliver",j("receiver","外部人"),m));cmd("deliver",j("receiver","档案岗"),m);cmd("receive",j(),arch);assertEquals("显示名档案岗",p.getJSONObject("receiverSnapshot").getString("name"));}
    @Test void wrongOwnerAndMinimalSelectableOptions(){JSONObject outsider=s.saveMaster("owner",j("name","另一个委托方","code","OW2","account","私密账号"),m);assertFalse(s.choices("owner","").toJSONString().contains("私密账号"));assertTrue(s.choices("contract",outsider.getString("id")).isEmpty());assertThrows(IllegalArgumentException.class,()->advance(j("name","错选合同","ownerId",outsider.get("id"),"contractId",c.get("id"))));assertEquals(1,s.project(id,m).getIntValue("node"));}
    @Test void invitationAndPublicationEvidence(){p=s.create(j("method","谈判"),m);id=p.getString("id");n1();file("采购文件定稿");cmd("submitReview",j("finalDate","2027-01-01"),m);assertThrows(IllegalArgumentException.class,()->file("采购文件定稿"));assertThrows(IllegalArgumentException.class,()->cmd("reject",j(),aud));cmd("approve",j(),aud);JSONObject n=j("media","测试渠道","published","2027-01-02T10:00","link","https://example.invalid/a");assertThrows(IllegalArgumentException.class,()->advance(n));n.put("invited","2027-01-02T09:00");n.put("link","不是链接");assertThrows(IllegalArgumentException.class,()->advance(n));n.put("link","");file("公告凭证");advance(n);assertEquals(3,p.getIntValue("node"));}
    @Test void bidsRankingDatesAndObjections(){n1();n2();file("开标一览表");file("签到表");JSONObject supplier=j("name"," A ","bid",true);JSONObject opening=j("at","2027-01-10T10:00","bids",JSONArray.of(supplier));assertThrows(IllegalArgumentException.class,()->advance(opening));supplier.put("price",1000);supplier.put("received","2027-01-11T10:00");assertThrows(IllegalArgumentException.class,()->advance(opening));supplier.put("received","2027-01-10T09:59");opening.getJSONArray("bids").add(j("name","A","bid",false));assertThrows(IllegalArgumentException.class,()->advance(opening));opening.getJSONArray("bids").remove(1);opening.getJSONArray("bids").add(j("name","外部B","bid",false,"contact","自由填写联系人"));advance(opening);assertThrows(IllegalArgumentException.class,()->file("签到表"));n4();JSONObject conclusion=j("date","2027-01-12","method","综合评估法","winner","A","rank",JSONArray.of("A","A"));file("评审报告");assertThrows(IllegalArgumentException.class,()->advance(conclusion));conclusion.put("rank",JSONArray.of("A"));conclusion.put("price",950);advance(conclusion);assertEquals(1000,p.getJSONObject("n3").getJSONArray("bids").getJSONObject(0).getIntValue("price"));assertThrows(IllegalArgumentException.class,()->advance(j("start","2027-01-11")));assertThrows(IllegalArgumentException.class,()->advance(j("start","2027-01-13","sent","2027-01-12")));assertThrows(IllegalArgumentException.class,()->advance(j("start","2027-01-13","objection",true)));advance(j("start","2027-01-13","objection",false,"summary","已撤销"));assertFalse(p.getJSONObject("n6").containsKey("summary"));assertEquals(1,s.files(id,m).stream().filter(x->x.getString("name").equals("中标通知书")).count());assertFalse(s.files(id,m).stream().anyMatch(x->x.getString("name").equals("未中标通知书")));}
    @Test void smsNotRosterChange(){n1();n2();n3();n4();JSONObject task=e.view(eid,m.id(),false,false);String notice=task.getJSONArray("notices").stream().map(z->(JSONObject)z).filter(z->z.getString("kind").equals("REMINDER_SMS")).findFirst().orElseThrow().getString("id");x("sms",j("noticeId",notice,"result","DELIVERED"),"模拟通道");file("评审报告");advance(j("date","2027-01-12","method","综合评估法","winner","模拟甲"));advance(j("start","2027-01-13"));cmd("seal",j(),m);assertThrows(IllegalArgumentException.class,()->e.issueDemoCode(eid,"C1","模拟通道"));}
    @Test void futureOpeningAndSnapshots(){n1();n2();file("开标一览表");file("签到表");JSONObject future=j("at","2027-03-10T12:00","bids",JSONArray.of(j("name","外部供应商","bid",true,"price",120)));cmd("save",future,m);assertThrows(IllegalArgumentException.class,()->advance(j()));assertEquals(3,s.project(id,m).getIntValue("node"));assertThrows(IllegalArgumentException.class,()->cmd("expert",j(),m));future.put("at","2027-01-10T12:00");advance(future);assertEquals("显示名甲",p.getJSONObject("n3").getJSONObject("hostSnapshot").getString("name"));ctx.getBean(JdbcTemplate.class).update("update sys_user set realname='新显示名' where id='甲'");assertEquals("显示名甲",s.project(id,m).getJSONObject("managerSnapshot").getString("name"));assertThrows(IllegalArgumentException.class,()->cmd("expert",j("start","2027-01-01T10:00"),m));}
    @Test void namedApprovalAndIneligibleHandover(){n1();assertThrows(IllegalArgumentException.class,()->cmd("transfer",j("manager","助理"),m));file("采购文件定稿");assertThrows(IllegalArgumentException.class,()->cmd("submitReview",j("finalDate","2027-01-02","reviewerId","乙"),m));cmd("submitReview",j("finalDate","2027-01-02","reviewerId","审核岗"),m);var substitute=new BusinessWorkflow.User("乙",false,true,false);assertTrue(s.todo(substitute).isEmpty());assertThrows(IllegalArgumentException.class,()->cmd("approve",j(),substitute));cmd("approve",j(),aud);assertEquals("已通过",p.getJSONObject("n2").getString("status"));}
    @Test void conflictingApproval()throws Exception {
        n1();
        file("采购文件定稿");
        cmd("submitReview",j("finalDate","2027-01-01"),m);
        int v=p.getIntValue("rev");
        var exec=Executors.newFixedThreadPool(2);
        var latch=new CountDownLatch(1);
        Callable<Boolean> attempt=()-> {
            latch.await();
            try {
                s.command(id,"approve",j("rev",v),aud);
                return true;
            }
            catch(IllegalArgumentException ex) {
                return false;
            }
        };
        try {
            var a=exec.submit(attempt);
            var b=exec.submit(attempt);
            latch.countDown();
            assertNotEquals(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS));
        }
        finally {
            exec.shutdownNow();
        }
    }
    @Test void binaryAndIntegrity() {
        byte[] bytes= {
            0,12,-1,22
        };
        String fid=s.upload(id,"委托函","proof.bin",bytes,m);
        assertArrayEquals(bytes,s.file(id,fid,m));
        assertThrows(IllegalArgumentException.class,()->s.file(id,fid,other));
        ctx.getBean(JdbcTemplate.class).update("update tender_biz_material set content=? where id=?",new byte[] {
            1
        },fid);
        assertThrows(IllegalArgumentException.class,()->s.file(id,fid,m));
    }
    @Test void mvcPermissionsAndProjectEndpoints()throws Exception {
        var sm=new org.apache.shiro.mgt.DefaultSecurityManager();
        var realm=new org.apache.shiro.realm.AuthorizingRealm() {
            protected org.apache.shiro.authz.AuthorizationInfo doGetAuthorizationInfo(org.apache.shiro.subject.PrincipalCollection principals) {
                var info=new org.apache.shiro.authz.SimpleAuthorizationInfo();
                info.addStringPermission("tender:business:edit");
                info.addStringPermission("tender:business:read");
                return info;
            }
            protected org.apache.shiro.authc.AuthenticationInfo doGetAuthenticationInfo(org.apache.shiro.authc.AuthenticationToken t) {
                return null;
            }
        };
        sm.setRealm(realm);
        var login=new org.jeecg.common.system.vo.LoginUser();
        login.setId("HTTP甲");
        var sub=new org.apache.shiro.subject.Subject.Builder(sm).principals(new org.apache.shiro.subject.SimplePrincipalCollection(login,realm.getName())).authenticated(true).buildSubject();
        org.apache.shiro.util.ThreadContext.bind(sub);
        try {
            var advisor=new org.apache.shiro.spring.security.interceptor.AuthorizationAttributeSourceAdvisor();
            advisor.setSecurityManager(sm);
            var proxy=new org.springframework.aop.framework.ProxyFactory(new BusinessController(s));
            proxy.setProxyTargetClass(true);
            proxy.addAdvisor(advisor);
            var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(proxy.getProxy()).build();
            var req=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/tender/business/projects").contentType("application/json").content(j("name","接口联调","method","询比").toJSONString());
            var resp=mvc.perform(req).andReturn().getResponse();
            assertEquals(200,resp.getStatus());
            var data=JSON.parseObject(resp.getContentAsString(StandardCharsets.UTF_8)).getJSONObject("result");
            assertEquals("HTTP甲",data.get("manager"));
            var board=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/tender/business/report")).andReturn().getResponse();
            assertEquals(1,JSON.parseObject(board.getContentAsString(StandardCharsets.UTF_8)).getJSONObject("result").getIntValue("projects"));
            assertThrows(jakarta.servlet.ServletException.class,()->mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/tender/business/export")));
        }
        finally {
            org.apache.shiro.util.ThreadContext.remove();
            sm.destroy();
        }
    }
    @Test void allMethodsAndChargeModes() {
        for(String method:BusinessWorkflow.METHODS) {
            JSONObject row=s.create(j("method",method),m);
            assertEquals(method,row.get("method"));
            assertEquals(method,row.getJSONObject("config").get("code"));
        }
        for(String mode:List.of("固定","按项目累计")) {
            JSONObject ct=s.saveMaster("contract",j("code",mode,"ownerId",o.get("id"),"kind","单次","mode",mode,"amount",350),m);
            JSONObject row=s.create(j("method","竞价"),m);
            JSONObject next=s.command(row.getString("id"),"advance",j("rev",1,"name","费用验算","contractId",ct.get("id"),"ownerId",o.get("id")),m);
            assertEquals(350,next.getIntValue("fee"));
        }
        assertEquals(700,s.report(m,j()).getIntValue("receivable"));
        assertTrue(s.todo(other).isEmpty());
    }
}
