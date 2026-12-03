/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.pdfbox.pdmodel.common.function.type4;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Stack;

/**
 * Represents an instruction sequence, a combination of values, operands and nested procedures.
 *
 */
public class InstructionSequence
{

    private final List<Object> instructions = new java.util.ArrayList<Object>();

    // number of instructions including those of nested procedures, -1 if not yet counted
    private int instructionCount = -1;

    /**
     * Add a name (ex. an operator)
     * @param name the name
     */
    public void addName(String name)
    {
        this.instructions.add(name);
        this.instructionCount = -1;
    }

    /**
     * Adds an int value.
     * @param value the value
     */
    public void addInteger(int value)
    {
        this.instructions.add(value);
        this.instructionCount = -1;
    }

    /**
     * Adds a real value.
     * @param value the value
     */
    public void addReal(float value)
    {
        this.instructions.add(value);
        this.instructionCount = -1;
    }

    /**
     * Adds a bool value.
     * @param value the value
     */
    public void addBoolean(boolean value)
    {
        this.instructions.add(value);
        this.instructionCount = -1;
    }

    /**
     * Adds a proc (sub-sequence of instructions).
     * @param child the child proc
     */
    public void addProc(InstructionSequence child)
    {
        this.instructions.add(child);
        this.instructionCount = -1;
    }

    /**
     * Executes the instruction sequence.
     * @param context the execution context
     */
    public void execute(ExecutionContext context)
    {
        try
        {
            context.enterSequence(this);
            Stack<Object> stack = context.getStack();
            for (Object o : instructions)
            {
                if (o instanceof String)
                {
                    String name = (String)o;
                    Operator cmd = context.getOperators().getOperator(name);
                    if (cmd != null)
                    {
                        cmd.execute(context);
                    }
                    else
                    {
                        throw new UnsupportedOperationException("Unknown operator or name: " + name);
                    }
                }
                else
                {
                    stack.push(o);
                }
                context.instructionExecuted();
            }

            //Handles top-level procs that simply need to be executed
            while (!stack.isEmpty() && stack.peek() instanceof InstructionSequence)
            {
                InstructionSequence nested = (InstructionSequence)stack.pop();
                nested.execute(context);
            }
        }
        finally
        {
            context.leaveSequence();
        }
    }

    /**
     * Returns the number of instructions of this sequence, including those of nested procedures.
     *
     * @return the number of instructions
     */
    int getInstructionCount()
    {
        if (instructionCount >= 0)
        {
            return instructionCount;
        }
        // without recursion, as the nesting depth of the procedures isn't limited when parsing
        int count = 0;
        Deque<InstructionSequence> sequences = new ArrayDeque<InstructionSequence>();
        sequences.push(this);
        while (!sequences.isEmpty())
        {
            List<Object> sequenceInstructions = sequences.pop().instructions;
            count += sequenceInstructions.size();
            for (Object o : sequenceInstructions)
            {
                if (o instanceof InstructionSequence)
                {
                    sequences.push((InstructionSequence) o);
                }
            }
        }
        instructionCount = count;
        return count;
    }

}
