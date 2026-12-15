package ru.rak.ha;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/** Bounded, deterministic math only. No scripts, reflection, I/O or vehicle commands. */
final class SensorExpression {
    private static final MathContext MC=MathContext.DECIMAL128;
    static final int MAX_VARS=16,MAX_LENGTH=256;
    private interface Node { BigDecimal eval(BigDecimal[] vars); }
    private final Node root;
    final Set<Integer> variables;
    private SensorExpression(Node root,Set<Integer> vars){this.root=root;variables=Collections.unmodifiableSet(new LinkedHashSet<>(vars));}
    static BigDecimal number(String raw){
        if(raw==null||raw.length()>128)throw new IllegalArgumentException("Число недопустимо");
        try{return bounded(new BigDecimal(raw.trim()));}catch(NumberFormatException e){throw new IllegalArgumentException("Некорректное число");}
    }
    private static BigDecimal bounded(BigDecimal n){
        if(n==null||Math.abs((long)n.scale())>128||n.precision()>128)throw new IllegalArgumentException("Число вне допустимого диапазона");
        return n;
    }
    static SensorExpression compile(String formula){
        if(formula==null||formula.trim().isEmpty()||formula.length()>MAX_LENGTH)throw new IllegalArgumentException("Введите формулу (до 256 символов)");
        Parser p=new Parser(formula);Node root=p.compare();p.skip();if(p.pos!=formula.length())throw p.error("Лишний символ");
        return new SensorExpression(root,p.vars);
    }
    BigDecimal evaluate(BigDecimal[] values){
        if(values==null||values.length!=MAX_VARS)throw new IllegalArgumentException("Переменные не заданы");
        for(int i:variables)if(values[i]==null)throw new IllegalArgumentException("Нет значения "+(char)('A'+i));
        return bounded(root.eval(values));
    }
    private static BigDecimal math(String op,BigDecimal a,BigDecimal b){
        switch(op){
            case "+":return bounded(a.add(b,MC));
            case "-":return bounded(a.subtract(b,MC));
            case "*":return bounded(a.multiply(b,MC));
            case "/":if(b.signum()==0)throw new IllegalArgumentException("Деление на ноль");return bounded(a.divide(b,MC));
        }
        int cmp=a.compareTo(b);boolean yes;
        switch(op){case ">":yes=cmp>0;break;case "<":yes=cmp<0;break;case ">=":yes=cmp>=0;break;case "<=":yes=cmp<=0;break;case "==":yes=cmp==0;break;case "!=":yes=cmp!=0;break;default:throw new IllegalArgumentException("Неизвестная операция");}
        return yes?BigDecimal.ONE:BigDecimal.ZERO;
    }
    private static final class Parser {
        final String text;int pos,depth,nodes;final Set<Integer> vars=new LinkedHashSet<>();
        Parser(String s){text=s;}
        void skip(){while(pos<text.length()&&Character.isWhitespace(text.charAt(pos)))pos++;}
        boolean take(String s){skip();if(!text.startsWith(s,pos))return false;pos+=s.length();return true;}
        IllegalArgumentException error(String msg){return new IllegalArgumentException(msg+" · позиция "+(pos+1));}
        Node node(Node n){if(++nodes>128)throw error("Слишком сложная формула");return n;}
        Node compare(){
            Node left=add();
            for(String op:new String[]{">=","<=","==","!=",">","<"})if(take(op)){Node right=add();return node(v->math(op,left.eval(v),right.eval(v)));}
            return left;
        }
        Node add(){
            Node left=mul();
            for(;;){String op=take("+")?"+":take("-")?"-":null;if(op==null)return left;Node a=left,b=mul();left=node(v->math(op,a.eval(v),b.eval(v)));}
        }
        Node mul(){
            Node left=unary();
            for(;;){String op=take("*")?"*":take("/")?"/":null;if(op==null)return left;Node a=left,b=unary();left=node(v->math(op,a.eval(v),b.eval(v)));}
        }
        Node unary(){
            if(++depth>24)throw error("Слишком глубокая формула");
            try{if(take("+"))return unary();if(take("-")){Node n=unary();return node(v->bounded(n.eval(v).negate(MC)));}return primary();}finally{depth--;}
        }
        Node primary(){
            skip();if(take("(")){Node n=compare();if(!take(")"))throw error("Ожидается )");return n;}
            if(pos>=text.length())throw error("Ожидается число или переменная");
            int start=pos;char ch=text.charAt(pos);
            if((ch>='0'&&ch<='9')||ch=='.'){
                while(pos<text.length()&&((text.charAt(pos)>='0'&&text.charAt(pos)<='9')||text.charAt(pos)=='.'))pos++;
                BigDecimal n=number(text.substring(start,pos));return node(v->n);
            }
            if(ch>='A'&&ch<'A'+MAX_VARS){pos++;int index=ch-'A';vars.add(index);return node(v->v[index]);}
            if(ch>='a'&&ch<='z'){
                while(pos<text.length()&&text.charAt(pos)>='a'&&text.charAt(pos)<='z')pos++;
                String name=text.substring(start,pos);
                int count;
                switch(name){case "abs":count=1;break;case "min":case "max":case "round":count=2;break;case "clamp":case "if":count=3;break;default:throw error("Неизвестная функция "+name);}
                if(!take("("))throw error("Ожидается (");
                Node[] args=new Node[count];for(int i=0;i<count;i++){if(i>0&&!take(","))throw error("Ожидается ,");args[i]=compare();}
                if(!take(")"))throw error("Ожидается )");
                return node(v->function(name,args,v));
            }
            throw error("Ожидается число или переменная A–P");
        }
    }
    private static BigDecimal function(String name,Node[] args,BigDecimal[] vars){
        BigDecimal a=args[0].eval(vars);
        if("abs".equals(name))return bounded(a.abs(MC));
        if("if".equals(name))return args[a.signum()!=0?1:2].eval(vars);
        BigDecimal b=args[1].eval(vars);
        switch(name){
            case "min":return a.min(b);
            case "max":return a.max(b);
            case "round":
                int places;
                try{places=b.intValueExact();}catch(ArithmeticException e){throw new IllegalArgumentException("Точность должна быть целым числом");}
                if(places<0||places>8)throw new IllegalArgumentException("Точность формулы: 0–8");
                return bounded(a.setScale(places,RoundingMode.HALF_UP));
            case "clamp":
                BigDecimal c=args[2].eval(vars);
                if(b.compareTo(c)>0)throw new IllegalArgumentException("Неверные границы clamp");
                return a.max(b).min(c);
            default:throw new IllegalArgumentException("Неизвестная функция");
        }
    }
}
