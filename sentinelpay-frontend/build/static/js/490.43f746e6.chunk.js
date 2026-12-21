"use strict";(globalThis.webpackChunksentinelpay_frontend=globalThis.webpackChunksentinelpay_frontend||[]).push([[490],{15490(e,r,a){a.r(r),a.d(r,{default:()=>W});var t=a(65043),o=a(35475),n=a(73216),i=a(24858),s=a(82703),l=a(85865),d=a(12110),c=a(26494),u=a(88446),m=a(14194),b=a(67784),f=a(51787),h=a(18483),p=a(17392),v=a(10611),g=a(11906),x=a(81637),A=a(39336),y=a(47260),w=a(72819),j=a(59758),C=a(47030),S=a(87977),$=a(23768),k=a(95187),P=a(27357),I=a(70579);const q={required:"Name is required",minLength:{value:2,message:"At least 2 characters"},maxLength:{value:100,message:"At most 100 characters"}},z={required:"Email is required",pattern:{value:/^[^\s@]+@[^\s@]+\.[^\s@]+$/,message:"Enter a valid email address"}},M={required:"Password is required",pattern:{value:/^(?=.*[0-9]).{6,}$/,message:"Min 6 characters, at least 1 digit"}};function W(){var e,r,a,W;const{registerUser:B}=(0,k.As)(),L=(0,n.Zp)(),[R,N]=(0,t.useState)(!1),[T,D]=(0,t.useState)(""),[E,H]=(0,t.useState)(!1),{register:O,handleSubmit:_,watch:F,formState:{errors:U}}=(0,i.mN)(),X=F("password",""),Z=function(){let e=arguments.length>0&&void 0!==arguments[0]?arguments[0]:"",r=0;return e.length>=6&&(r+=25),e.length>=10&&(r+=25),/[0-9]/.test(e)&&(r+=25),/[A-Z]/.test(e)&&(r+=15),/[!@#$%^&*()_+\-=[\]{}|;]/.test(e)&&(r+=10),Math.min(r,100)}(X),{label:G,color:V}=(Y=Z)<=25?{label:"Weak",color:"error"}:Y<=50?{label:"Fair",color:"warning"}:Y<=75?{label:"Good",color:"info"}:{label:"Strong",color:"success"};var Y;return(0,I.jsx)(s.A,{sx:{minHeight:"100vh",display:"flex",alignItems:"center",justifyContent:"center",bgcolor:"background.default",p:2},children:(0,I.jsxs)(s.A,{sx:{width:"100%",maxWidth:480},children:[(0,I.jsxs)(s.A,{sx:{textAlign:"center",mb:3},children:[(0,I.jsxs)(s.A,{sx:{display:"inline-flex",alignItems:"center",gap:1,mb:1},children:[(0,I.jsx)(j.A,{sx:{fontSize:40,color:"primary.main"}}),(0,I.jsx)(l.A,{variant:"h4",fontWeight:800,color:"primary.main",children:"SentinelPay"})]}),(0,I.jsx)(l.A,{variant:"body2",color:"text.secondary",children:"Create your account"})]}),(0,I.jsx)(d.A,{elevation:0,sx:{border:"1px solid",borderColor:"divider"},children:(0,I.jsxs)(c.A,{sx:{p:4},children:[(0,I.jsx)(l.A,{variant:"h5",fontWeight:700,mb:.5,children:"Create account"}),(0,I.jsxs)(l.A,{variant:"body2",color:"text.secondary",mb:3,children:["Already have an account?"," ",(0,I.jsx)(u.A,{component:o.N_,to:"/login",fontWeight:600,children:"Sign in"})]}),T&&(0,I.jsx)(m.A,{severity:"error",sx:{mb:2,borderRadius:2},children:T}),(0,I.jsxs)(s.A,{component:"form",onSubmit:_(async e=>{if(e.password!==e.confirm)return void D("Passwords do not match");const r=S.A.sanitize(e.name.trim()),a=S.A.sanitize(e.email.trim());H(!0),D("");try{const t=await B(r,a,e.password);$.Ay.success(`Welcome, ${t.name}! Your UPI ID is ${t.upiId}`),L("/dashboard",{replace:!0})}catch(t){D(t.message||"Registration failed. Please try again.")}finally{H(!1)}}),noValidate:!0,children:[(0,I.jsx)(b.A,{fullWidth:!0,label:"Full name",autoFocus:!0,...O("name",q),error:!!U.name,helperText:null===(e=U.name)||void 0===e?void 0:e.message,sx:{mb:2}}),(0,I.jsx)(b.A,{fullWidth:!0,label:"Email address",type:"email",autoComplete:"email",...O("email",z),error:!!U.email,helperText:null===(r=U.email)||void 0===r?void 0:r.message,sx:{mb:2}}),(0,I.jsx)(b.A,{fullWidth:!0,label:"Password",type:R?"text":"password",...O("password",M),error:!!U.password,helperText:(null===(a=U.password)||void 0===a?void 0:a.message)||"Min 6 characters, at least 1 digit",sx:{mb:X?.5:2},InputProps:{endAdornment:(0,I.jsxs)(f.A,{position:"end",children:[(0,I.jsx)(h.A,{title:"Min 6 chars, at least 1 digit",children:(0,I.jsx)(C.A,{fontSize:"small",sx:{mr:.5,opacity:.4}})}),(0,I.jsx)(p.A,{onClick:()=>N(e=>!e),edge:"end",size:"small",children:R?(0,I.jsx)(w.A,{}):(0,I.jsx)(y.A,{})})]})}}),X&&(0,I.jsxs)(s.A,{sx:{mb:2,mt:.5},children:[(0,I.jsx)(v.A,{variant:"determinate",value:Z,color:V,sx:{borderRadius:4,height:5}}),(0,I.jsx)(l.A,{variant:"caption",color:`${V}.main`,sx:{float:"right"},children:G})]}),(0,I.jsx)(b.A,{fullWidth:!0,label:"Confirm password",type:R?"text":"password",...O("confirm",{required:"Please confirm your password"}),error:!!U.confirm,helperText:null===(W=U.confirm)||void 0===W?void 0:W.message,sx:{mb:3}}),(0,I.jsx)(g.A,{type:"submit",variant:"contained",fullWidth:!0,size:"large",disabled:E,sx:{py:1.5,fontSize:"1rem"},children:E?(0,I.jsx)(x.A,{size:24,color:"inherit"}):"Create account"})]}),(0,I.jsx)(A.A,{sx:{my:2.5},children:(0,I.jsx)(l.A,{variant:"caption",color:"text.secondary",fontWeight:600,children:"OR"})}),(0,I.jsx)(P.A,{mode:"signup",onError:D})]})}),(0,I.jsx)(l.A,{variant:"caption",color:"text.secondary",display:"block",textAlign:"center",mt:2,children:"A bank account and UPI ID are created automatically on registration."})]})})}},47030(e,r,a){var t=a(24994);r.A=void 0;var o=t(a(40039)),n=a(70579);r.A=(0,o.default)((0,n.jsx)("path",{d:"M11 7h2v2h-2zm0 4h2v6h-2zm1-9C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2m0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8"}),"InfoOutlined")},10611(e,r,a){a.d(r,{A:()=>B});var t=a(98587),o=a(58168),n=a(65043),i=a(58387),s=a(98610),l=a(83290),d=a(60061),c=a(59570),u=a(6803),m=a(34535),b=a(98206),f=a(92532),h=a(72372);function p(e){return(0,h.Ay)("MuiLinearProgress",e)}(0,f.A)("MuiLinearProgress",["root","colorPrimary","colorSecondary","determinate","indeterminate","buffer","query","dashed","dashedColorPrimary","dashedColorSecondary","bar","barColorPrimary","barColorSecondary","bar1Indeterminate","bar1Determinate","bar1Buffer","bar2Indeterminate","bar2Buffer"]);var v=a(70579);const g=["className","color","value","valueBuffer","variant"];let x,A,y,w,j,C,S=e=>e;const $=(0,l.i7)(x||(x=S`
  0% {
    left: -35%;
    right: 100%;
  }

  60% {
    left: 100%;
    right: -90%;
  }

  100% {
    left: 100%;
    right: -90%;
  }
`)),k=(0,l.i7)(A||(A=S`
  0% {
    left: -200%;
    right: 100%;
  }

  60% {
    left: 107%;
    right: -8%;
  }

  100% {
    left: 107%;
    right: -8%;
  }
`)),P=(0,l.i7)(y||(y=S`
  0% {
    opacity: 1;
    background-position: 0 -23px;
  }

  60% {
    opacity: 0;
    background-position: 0 -23px;
  }

  100% {
    opacity: 1;
    background-position: -200px -23px;
  }
`)),I=(e,r)=>"inherit"===r?"currentColor":e.vars?e.vars.palette.LinearProgress[`${r}Bg`]:"light"===e.palette.mode?(0,d.a)(e.palette[r].main,.62):(0,d.e$)(e.palette[r].main,.5),q=(0,m.Ay)("span",{name:"MuiLinearProgress",slot:"Root",overridesResolver:(e,r)=>{const{ownerState:a}=e;return[r.root,r[`color${(0,u.A)(a.color)}`],r[a.variant]]}})(e=>{let{ownerState:r,theme:a}=e;return(0,o.A)({position:"relative",overflow:"hidden",display:"block",height:4,zIndex:0,"@media print":{colorAdjust:"exact"},backgroundColor:I(a,r.color)},"inherit"===r.color&&"buffer"!==r.variant&&{backgroundColor:"none","&::before":{content:'""',position:"absolute",left:0,top:0,right:0,bottom:0,backgroundColor:"currentColor",opacity:.3}},"buffer"===r.variant&&{backgroundColor:"transparent"},"query"===r.variant&&{transform:"rotate(180deg)"})}),z=(0,m.Ay)("span",{name:"MuiLinearProgress",slot:"Dashed",overridesResolver:(e,r)=>{const{ownerState:a}=e;return[r.dashed,r[`dashedColor${(0,u.A)(a.color)}`]]}})(e=>{let{ownerState:r,theme:a}=e;const t=I(a,r.color);return(0,o.A)({position:"absolute",marginTop:0,height:"100%",width:"100%"},"inherit"===r.color&&{opacity:.3},{backgroundImage:`radial-gradient(${t} 0%, ${t} 16%, transparent 42%)`,backgroundSize:"10px 10px",backgroundPosition:"0 -23px"})},(0,l.AH)(w||(w=S`
    animation: ${0} 3s infinite linear;
  `),P)),M=(0,m.Ay)("span",{name:"MuiLinearProgress",slot:"Bar1",overridesResolver:(e,r)=>{const{ownerState:a}=e;return[r.bar,r[`barColor${(0,u.A)(a.color)}`],("indeterminate"===a.variant||"query"===a.variant)&&r.bar1Indeterminate,"determinate"===a.variant&&r.bar1Determinate,"buffer"===a.variant&&r.bar1Buffer]}})(e=>{let{ownerState:r,theme:a}=e;return(0,o.A)({width:"100%",position:"absolute",left:0,bottom:0,top:0,transition:"transform 0.2s linear",transformOrigin:"left",backgroundColor:"inherit"===r.color?"currentColor":(a.vars||a).palette[r.color].main},"determinate"===r.variant&&{transition:"transform .4s linear"},"buffer"===r.variant&&{zIndex:1,transition:"transform .4s linear"})},e=>{let{ownerState:r}=e;return("indeterminate"===r.variant||"query"===r.variant)&&(0,l.AH)(j||(j=S`
      width: auto;
      animation: ${0} 2.1s cubic-bezier(0.65, 0.815, 0.735, 0.395) infinite;
    `),$)}),W=(0,m.Ay)("span",{name:"MuiLinearProgress",slot:"Bar2",overridesResolver:(e,r)=>{const{ownerState:a}=e;return[r.bar,r[`barColor${(0,u.A)(a.color)}`],("indeterminate"===a.variant||"query"===a.variant)&&r.bar2Indeterminate,"buffer"===a.variant&&r.bar2Buffer]}})(e=>{let{ownerState:r,theme:a}=e;return(0,o.A)({width:"100%",position:"absolute",left:0,bottom:0,top:0,transition:"transform 0.2s linear",transformOrigin:"left"},"buffer"!==r.variant&&{backgroundColor:"inherit"===r.color?"currentColor":(a.vars||a).palette[r.color].main},"inherit"===r.color&&{opacity:.3},"buffer"===r.variant&&{backgroundColor:I(a,r.color),transition:"transform .4s linear"})},e=>{let{ownerState:r}=e;return("indeterminate"===r.variant||"query"===r.variant)&&(0,l.AH)(C||(C=S`
      width: auto;
      animation: ${0} 2.1s cubic-bezier(0.165, 0.84, 0.44, 1) 1.15s infinite;
    `),k)}),B=n.forwardRef(function(e,r){const a=(0,b.b)({props:e,name:"MuiLinearProgress"}),{className:n,color:l="primary",value:d,valueBuffer:m,variant:f="indeterminate"}=a,h=(0,t.A)(a,g),x=(0,o.A)({},a,{color:l,variant:f}),A=(e=>{const{classes:r,variant:a,color:t}=e,o={root:["root",`color${(0,u.A)(t)}`,a],dashed:["dashed",`dashedColor${(0,u.A)(t)}`],bar1:["bar",`barColor${(0,u.A)(t)}`,("indeterminate"===a||"query"===a)&&"bar1Indeterminate","determinate"===a&&"bar1Determinate","buffer"===a&&"bar1Buffer"],bar2:["bar","buffer"!==a&&`barColor${(0,u.A)(t)}`,"buffer"===a&&`color${(0,u.A)(t)}`,("indeterminate"===a||"query"===a)&&"bar2Indeterminate","buffer"===a&&"bar2Buffer"]};return(0,s.A)(o,p,r)})(x),y=(0,c.I)(),w={},j={bar1:{},bar2:{}};if("determinate"===f||"buffer"===f)if(void 0!==d){w["aria-valuenow"]=Math.round(d),w["aria-valuemin"]=0,w["aria-valuemax"]=100;let e=d-100;y&&(e=-e),j.bar1.transform=`translateX(${e}%)`}else 0;if("buffer"===f)if(void 0!==m){let e=(m||0)-100;y&&(e=-e),j.bar2.transform=`translateX(${e}%)`}else 0;return(0,v.jsxs)(q,(0,o.A)({className:(0,i.A)(A.root,n),ownerState:x,role:"progressbar"},w,{ref:r},h,{children:["buffer"===f?(0,v.jsx)(z,{className:A.dashed,ownerState:x}):null,(0,v.jsx)(M,{className:A.bar1,ownerState:x,style:j.bar1}),"determinate"===f?null:(0,v.jsx)(W,{className:A.bar2,ownerState:x,style:j.bar2})]}))})}}]);
//# sourceMappingURL=490.43f746e6.chunk.js.map