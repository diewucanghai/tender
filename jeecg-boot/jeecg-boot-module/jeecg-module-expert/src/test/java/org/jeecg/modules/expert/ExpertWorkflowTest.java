package org.jeecg.modules.expert;
import com.alibaba.fastjson2.*;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.FileSystemResource;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import javax.sql.DataSource;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
class ExpertWorkflowTest {
    @Configuration @EnableTransactionManagement(proxyTargetClass=true) static class Config {
        @Bean DataSource dataSource() {
            String port=System.getenv("EXPERT_ISOLATED_MYSQL_PORT");
            if(port!=null) {
                if(!port.matches("[0-9]{4,5}"))throw new IllegalArgumentException("Test port");
                return new DriverManagerDataSource("jdbc:mysql://127.0.0.1:"+port+"/expert_test_"+UUID.randomUUID().toString().replace("-","")+"?createDatabaseIfNotExist=true&allowPublicKeyRetrieval=true&useSSL=false&serverTimezone=UTC","root",System.getenv("EXPERT_ISOLATED_MYSQL_PASSWORD"));
            }
            return new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","sa","");
        }
        @Bean DataSourceTransactionManager transactionManager(DataSource ds) {
            return new DataSourceTransactionManager(ds);
        }
        @Bean JdbcTemplate jdbcTemplate(DataSource ds) {
            return new JdbcTemplate(ds);
        }
        @Bean ExpertWorkflow expertWorkflow(JdbcTemplate j) {
            return new ExpertWorkflow(j);
        }
    }
    AnnotationConfigApplicationContext ctx;
    ExpertWorkflow s;
    String cat,backup,rule,id;
    @BeforeEach void init() {
        ctx=new AnnotationConfigApplicationContext(Config.class);
        Path sql=Path.of("../../jeecg-module-system/jeecg-system-start/src/main/resources/flyway/sql/mysql/V3.9.6_2__expert_workflow.sql");
        new ResourceDatabasePopulator(new FileSystemResource(sql)).execute(ctx.getBean(DataSource.class));
        s=ctx.getBean(ExpertWorkflow.class);
        cat=category("施工");
        backup=category("造价");
        rule=s.saveMaster("rule",JSONObject.of("name","演示规则","ratio",2,"banBad",true),"维护岗").getString("id");
    }
    @AfterEach void close() {
        ctx.close();
    }
    String category(String name) {
        return s.saveMaster("category",JSONObject.of("name",name,"code",name,"library","测试库","active",true),"维护岗").getString("id");
    }
    JSONObject expert(String name,String cat) {
        return JSONObject.of("name",name,"unit","模拟单位"+name,"phone","13900000001","regions",JSONArray.of("天津"),"categories",JSONArray.of(cat),"active",true);
    }
    JSONObject application() {
        return JSONObject.of("project","TEST-001","purchase",1,"owner","模拟业主","start","2027-01-15T09:00","total",5,"experts",4,"owners",1,"groups",JSONArray.of(JSONObject.of("category",cat,"region","天津","count",2),JSONObject.of("category",backup,"region","天津","count",2)));
    }
    void cmd(String act,JSONObject b,String who) {
        b.put("requestId",UUID.randomUUID().toString());
        s.command(id,act,b,who);
    }
    JSONObject view() {
        return s.view(id,"经理甲",false,false);
    }
    void start() {
        id=s.draft(application(),"经理甲");
        cmd("submit",new JSONObject(),"经理甲");
        cmd("draw",JSONObject.of("ruleId",rule),"抽取岗");
    }
    void call(String alias,String result) {
        cmd("call",JSONObject.of("alias",alias,"result",result),"模拟通道");
    }
    @Test void completeAndLeave() {
        for(int i=0;i<8;i++)s.saveMaster("expert",expert("模拟"+i,i<4?cat:backup),"维护岗");
        for(String flag:List.of("bad","active","avoid")) {
            var p=expert("排除"+flag,cat);
            p.put(flag,flag.equals("avoid")?JSONArray.of("模拟业主"):!flag.equals("active"));
            s.saveMaster("expert",p,"维护岗");
        }
        start();
        assertEquals(8,view().getJSONArray("queue").size());
        assertFalse(view().toJSONString().contains("13900000001"));
        call("C1","NO_ANSWER");
        call("C2","YES");
        call("C3","YES");
        call("C5","REJECT");
        call("C6","YES");
        call("C7","YES");
        assertEquals("READY",view().getString("phase"));
        cmd("return",new JSONObject(),"抽取岗");
        cmd("confirm",new JSONObject(),"经理甲");
        cmd("leave",JSONObject.of("alias","C2","code","invalid","reason","时间冲突"),"模拟通道");
        assertEquals("CONFIRMED",view().getString("phase"));
        cmd("leave",JSONObject.of("alias","C2","code",s.issueDemoCode(id,"C2","模拟通道"),"reason","时间冲突"),"模拟通道");
        call("C4","YES");
        cmd("return",new JSONObject(),"抽取岗");
        cmd("confirm",new JSONObject(),"经理甲");
        assertThrows(IllegalArgumentException.class,()->s.view(id,"经理乙",false,true));
        assertFalse(s.view(id,"经理甲",false,true).toJSONString().contains("13900000001"));
        cmd("open",new JSONObject(),"开标岗");
        assertTrue(s.view(id,"经理甲",false,true).toJSONString().contains("13900000001"));
        assertFalse(view().toJSONString().contains("13900000001"));
        assertTrue(s.evidence(id,"经理甲",false,false).getJSONArray("history").size()>10);
    }
    @Test void shortageAdjustAndFallback() {
        String spare=category("备用");
        for(int i=0;i<4;i++)s.saveMaster("expert",expert("备用"+i,spare),"维护岗");
        start();
        assertEquals("SHORT",view().getString("phase"));
        assertEquals("SHORTAGE_SMS",view().getJSONArray("notices").getJSONObject(0).getString("kind"));
        cmd("adjust",JSONObject.of("group",0,"backup",spare),"经理甲");
        cmd("draw",JSONObject.of(),"抽取岗");
        call("C1","YES");
        call("C2","YES");
        assertEquals("SHORT",view().getString("phase"));
        for(int i=0;i<2;i++)s.saveMaster("expert",expert("新"+i,backup),"维护岗");
        cmd("draw",JSONObject.of(),"抽取岗");
        call("C5","YES");
        call("C6","YES");
        assertEquals("READY",view().getString("phase"));
    }
    @Test void invalidBatchRollbackCancel() {
        var bad=expert("错误",cat);
        bad.put("phone","x");
        assertThrows(IllegalArgumentException.class,()->s.importExperts(JSONArray.of(expert("首行",cat),bad),"维护岗"));
        assertTrue(s.list("expert",null).isEmpty());
        JSONObject b=application();
        b.put("total",6);
        id=s.draft(b,"经理甲");
        assertThrows(IllegalArgumentException.class,()->cmd("submit",JSONObject.of(),"经理甲"));
        assertThrows(IllegalArgumentException.class,()->cmd("cancel",JSONObject.of(),"经理乙"));
        cmd("cancel",JSONObject.of(),"经理甲");
        assertThrows(IllegalArgumentException.class,()->call("C1","YES"));
        assertEquals("CANCELLED",view().getString("state"));
    }
    @Test void smsReceiptAndReplay() {
        for(int i=0;i<8;i++)s.saveMaster("expert",expert("测试"+i,i<4?cat:backup),"维护岗");
        start();
        call("C1","YES");
        JSONObject sms=ExpertWorkflow.objects(view(),"notices").stream().filter(n->"REMINDER_SMS".equals(n.getString("kind"))).findFirst().orElseThrow();
        cmd("sms",JSONObject.of("noticeId",sms.getString("id"),"result","FAILED"),"通道");
        cmd("sms",JSONObject.of("noticeId",sms.getString("id"),"result","DELIVERED"),"通道");
        assertThrows(IllegalArgumentException.class,()->cmd("sms",JSONObject.of("noticeId",sms.getString("id"),"result","FAILED"),"通道"));
    }
    @Test void httpDraftAndRead()throws Exception {
        org.jeecg.common.system.vo.LoginUser user=new org.jeecg.common.system.vo.LoginUser();
        user.setId("HTTP-MANAGER");
        var sm=new org.apache.shiro.mgt.DefaultSecurityManager();
        var realm=new org.apache.shiro.realm.SimpleAccountRealm();
        sm.setRealm(realm);
        var subject=new org.apache.shiro.subject.Subject.Builder(sm).principals(new org.apache.shiro.subject.SimplePrincipalCollection(user,"pilot")).authenticated(true).buildSubject();
        org.apache.shiro.util.ThreadContext.bind(subject);
        try {
            var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new ExpertController(s,false)).build();
            var post=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/tender/expert/tasks").contentType("application/json").content(application().toJSONString());
            var response=mvc.perform(post).andReturn().getResponse();
            assertEquals(200,response.getStatus());
            id=JSON.parseObject(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).getJSONObject("result").getString("id");
            assertNotNull(id);
            assertEquals("DRAFT",s.view(id,"HTTP-MANAGER",false,false).getString("phase"));
        }
        finally {
            org.apache.shiro.util.ThreadContext.remove();
        }
    }
    @Test void httpChainWithPermissions()throws Exception {
        var sm=new org.apache.shiro.mgt.DefaultSecurityManager();
        var realm=new org.apache.shiro.realm.AuthorizingRealm() {
            @Override protected org.apache.shiro.authz.AuthorizationInfo doGetAuthorizationInfo(org.apache.shiro.subject.PrincipalCollection p) {
                var info=new org.apache.shiro.authz.SimpleAuthorizationInfo();
                info.addStringPermission("tender:expert:*");
                return info;
            }
            @Override protected org.apache.shiro.authc.AuthenticationInfo doGetAuthenticationInfo(org.apache.shiro.authc.AuthenticationToken t) {
                return null;
            }
        };
        sm.setRealm(realm);
        var user=new org.jeecg.common.system.vo.LoginUser();
        user.setId("HTTP-TEST");
        var subject=new org.apache.shiro.subject.Subject.Builder(sm).principals(new org.apache.shiro.subject.SimplePrincipalCollection(user,realm.getName())).authenticated(true).buildSubject();
        org.apache.shiro.util.ThreadContext.bind(subject);
        try {
            var advisor=new org.apache.shiro.spring.security.interceptor.AuthorizationAttributeSourceAdvisor();
            advisor.setSecurityManager(sm);
            var proxy=new org.springframework.aop.framework.ProxyFactory(new ExpertController(s,true));
            proxy.setProxyTargetClass(true);
            proxy.addAdvisor(advisor);
            var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(proxy.getProxy()).build();
            class Api {
                JSONObject post(String path,Object data)throws Exception {
                    var r=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/tender/expert"+path).contentType("application/json").content(JSON.toJSONString(data))).andReturn().getResponse();
                    assertEquals(200,r.getStatus());
                    JSONObject j=JSON.parseObject(r.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
                    assertTrue(j.getBooleanValue("success"),j.toString());
                    return j;
                }
                void action(String path,JSONObject data)throws Exception {
                    data.put("requestId",UUID.randomUUID().toString());
                    post("/tasks/"+id+"/"+path,data);
                }
            }
            Api api=new Api();
            JSONArray people=new JSONArray();
            for(int i=0;i<8;i++)people.add(expert("HTTP专家"+i,i<4?cat:backup));
            api.post("/import/preview",people);
            api.post("/import",people);
            id=api.post("/tasks",application()).getJSONObject("result").getString("id");
            api.action("submit",JSONObject.of());
            api.action("draw",JSONObject.of("ruleId",rule));
            for(String a:List.of("C1","C2","C5","C6"))api.action("call",JSONObject.of("alias",a,"result","YES"));
            api.action("return",JSONObject.of());
            api.action("confirm",JSONObject.of());
            String code=api.post("/tasks/"+id+"/demo-code/C1",JSONObject.of()).getJSONObject("result").getString("code");
            api.action("leave",JSONObject.of("alias","C1","code",code,"reason","模拟冲突"));
            api.action("call",JSONObject.of("alias","C3","result","YES"));
            api.action("return",JSONObject.of());
            api.action("confirm",JSONObject.of());
            var data=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/tender/expert/tasks/"+id+"/evidence")).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(data.contains("CONFIRMED"));
            assertFalse(data.contains("13900000001"));
            assertFalse(data.contains("digest"));
        }
        finally {
            org.apache.shiro.util.ThreadContext.remove();
            sm.destroy();
        }
    }
    @Test void masterLifecycle() {
        JSONObject p=expert("档案甲",cat);
        p.put("identity","110101199001010001");
        assertTrue(s.preview(JSONArray.of(p)).isEmpty());
        var saved=s.importExperts(JSONArray.of(p),"档案岗").getJSONObject(0);
        assertFalse(s.preview(JSONArray.of(p)).isEmpty());
        var stale=JSON.parseObject(saved.toJSONString());
        saved.put("score",90);
        s.saveMaster("expert",saved,"档案岗");
        assertThrows(IllegalArgumentException.class,()->s.saveMaster("expert",stale,"档案岗"));
        assertEquals(2,s.versions("expert",saved.getString("id")).size());
        assertFalse(s.exportExperts("档案岗").toJSONString().contains("1101011990"));
        s.classify("merge",cat,JSONObject.of("revision",1,"target",backup),"档案岗");
        assertEquals(backup,s.list("expert",null).get(0).getJSONArray("categories").getString(0));
        s.classify("split",backup,JSONObject.of("revision",1,"children",JSONArray.of(JSONObject.of("name","新一","code","N1"),JSONObject.of("name","新二","code","N2"))),"档案岗");
        assertEquals(4,s.list("category",null).size());
        assertFalse(s.versions("category",backup).get(0).getBooleanValue("active"));
    }
    @Test void concurrentDuplicateCallback()throws Exception {
        for(int i=0;i<8;i++)s.saveMaster("expert",expert("专家"+i,i<4?cat:backup),"维护岗");
        start();
        ExecutorService es=Executors.newFixedThreadPool(2);
        try {
            var go=new CountDownLatch(1);
            Callable<Void> f=()-> {
                go.await();
                s.command(id,"call",JSONObject.of("alias","C1","result","YES","requestId","provider-receipt-001"),"模拟通道");
                return null;
            };
            var a=es.submit(f);
            var b=es.submit(f);
            go.countDown();
            a.get(10,TimeUnit.SECONDS);
            b.get(10,TimeUnit.SECONDS);
            assertEquals(1,ExpertWorkflow.confirmed(view(),0));
            assertEquals(1,ExpertWorkflow.objects(view(),"notices").stream().filter(n->"REMINDER_SMS".equals(n.getString("kind"))).count());
        }
        finally {
            es.shutdownNow();
        }
    }
}
