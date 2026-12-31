grammar Feedback;

@lexer::members {
    boolean upper;
}

start
    : 'shout' { ((FeedbackLexer) _input.getTokenSource()).upper = true; } WORD WORD EOF
    ;

WORD
    : { !upper }? [a-z]+
    | { upper }? [A-Z]+
    ;

WS
    : ' '+ -> skip
    ;
