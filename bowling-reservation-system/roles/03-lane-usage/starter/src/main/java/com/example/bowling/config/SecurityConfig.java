package com.example.bowling.config;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {
 @Bean PasswordEncoder passwordEncoder(){return new BCryptPasswordEncoder();}
 private static final class AdminAccount extends User {
  final long memberId;
  AdminAccount(long memberId,String login,String password) {
   super(login,password,org.springframework.security.core.authority.AuthorityUtils.createAuthorityList("ROLE_ADMIN"));
   this.memberId=memberId;
  }
 }
 @Bean SecurityFilterChain chain(HttpSecurity http,JdbcTemplate jdbc,org.springframework.core.env.Environment environment)throws Exception{
  return http.authorizeHttpRequests(a->a.requestMatchers("/css/**","/error").permitAll().anyRequest().access((supplier,request)->{
    var auth=supplier.get();
    boolean admin=auth.getAuthorities().stream().anyMatch(grant->"ROLE_ADMIN".equals(grant.getAuthority()));
    if(admin && !environment.matchesProfiles("demo")){
     admin=auth.getPrincipal() instanceof AdminAccount account && jdbc.queryForObject("""
      SELECT COUNT(*) FROM MEMBER m JOIN MEMBER_IDENTITY i ON i.identity_id=m.identity_id
      WHERE m.member_id=? AND m.role='ADMIN' AND i.is_banned=0
      """,Integer.class,account.memberId)==1;
    }
    return new org.springframework.security.authorization.AuthorizationDecision(admin);
   }))
   .formLogin(f->f.defaultSuccessUrl("/lanes",true).permitAll()).logout(l->l.logoutSuccessUrl("/login")).build();
 }
 @Bean @Profile("demo") UserDetailsService demoUsers(PasswordEncoder encoder,@Value("${bowling.demo.admin-password:local-demo-only}") String password){
  return new InMemoryUserDetailsManager(User.withUsername("admin").password(encoder.encode(password)).roles("ADMIN").build());
 }
 @Bean @Profile("!demo") UserDetailsService dbUsers(JdbcTemplate jdbc){
  return login->jdbc.query("""
   SELECT m.member_id,m.login_id,m.password_hash FROM MEMBER m JOIN MEMBER_IDENTITY i ON i.identity_id=m.identity_id
   WHERE m.login_id=? AND m.role='ADMIN' AND i.is_banned=0
   """,(rs,i)->new AdminAccount(rs.getLong(1),rs.getString(2),rs.getString(3)),login)
   .stream().findFirst().orElseThrow(()->new UsernameNotFoundException("계정이 없습니다."));
 }
}
