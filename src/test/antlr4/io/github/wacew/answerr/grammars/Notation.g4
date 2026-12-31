grammar Notation;

start
    : expression EOF
    ;

expression
    : sum ('?' expression ':' expression)?
    ;

sum
    : product (('+' | '-') product)*
    ;

product
    : unary ('*' unary)*
    ;

unary
    : '-' unary
    | postfix
    ;

postfix
    : atom ('!' | '[' expression ']' | '(' expression ')')*
    ;

atom
    : NAME
    | '(' expression ')'
    | 'if' expression 'then' expression 'else' expression
    ;

NAME
    : [a-z]+
    ;

WS
    : ' '+ -> skip
    ;
